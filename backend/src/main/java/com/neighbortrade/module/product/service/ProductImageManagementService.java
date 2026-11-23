package com.neighbortrade.module.product.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.dto.ManagedProductImageResponse;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.repository.ProductAuditQueryRepository;
import com.neighbortrade.module.product.repository.ProductImageWriteRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.product.repository.ReservationOccupancyRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class ProductImageManagementService {

    private static final int MAX_IMAGES = 9;
    private static final String LOCAL_PROVIDER = "LOCAL";
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final ProductWriteRepository productWriteRepository;
    private final ProductAuditQueryRepository productAuditQueryRepository;
    private final ProductImageWriteRepository imageWriteRepository;
    private final ReservationOccupancyRepository reservationOccupancyRepository;
    private final ProductImageStorage imageStorage;
    private final ImageValidationService imageValidationService;
    private final AuditLogService auditLogService;
    private final ProductImageCleanupService imageCleanupService;
    private final SnowflakeIdGenerator idGenerator;

    public ProductImageManagementService(ProductWriteRepository productWriteRepository,
                                         ProductAuditQueryRepository productAuditQueryRepository,
                                         ProductImageWriteRepository imageWriteRepository,
                                         ReservationOccupancyRepository reservationOccupancyRepository,
                                         ProductImageStorage imageStorage,
                                         ImageValidationService imageValidationService,
                                         AuditLogService auditLogService,
                                         ProductImageCleanupService imageCleanupService,
                                         SnowflakeIdGenerator idGenerator) {
        this.productWriteRepository = productWriteRepository;
        this.productAuditQueryRepository = productAuditQueryRepository;
        this.imageWriteRepository = imageWriteRepository;
        this.reservationOccupancyRepository = reservationOccupancyRepository;
        this.imageStorage = imageStorage;
        this.imageValidationService = imageValidationService;
        this.auditLogService = auditLogService;
        this.imageCleanupService = imageCleanupService;
        this.idGenerator = idGenerator;
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public UploadResult upload(AuthenticatedUser actor,
                               Long productId,
                               String idempotencyKey,
                               MultipartFile file) {
        String key = normalizeIdempotencyKey(idempotencyKey);
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "image file is empty");
        }
        if (file.getSize() > ImageValidationService.MAX_IMAGE_BYTES) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE, "image file exceeds 10 MiB");
        }

        byte[] original;
        try {
            original = file.getBytes();
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "image file cannot be read");
        }
        ImageValidationService.ValidatedImage validated = imageValidationService.validate(original);
        String declaredType = file.getContentType();
        if (declaredType != null && !declaredType.isBlank()
                && !declaredType.trim().equalsIgnoreCase(validated.mimeType())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "declared Content-Type does not match the actual image format");
        }

        ProductWriteRepository.LockedProduct product = requireWritableProduct(actor, productId);
        String prefix = "products/" + productId + "/idem/" + key + "/";
        String objectKey = prefix + validated.sha256() + "." + validated.extension().orElseThrow();

        List<ProductImageWriteRepository.ImageRow> sameRequest =
                imageWriteRepository.findByObjectKeyPrefix(productId, prefix);
        if (!sameRequest.isEmpty()) {
            ProductImageWriteRepository.ImageRow existing = sameRequest.get(0);
            if (!objectKey.equals(existing.objectKey())) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT,
                        "Idempotency-Key was already used with different image content");
            }
            return new UploadResult(toManagedResponse(productId, existing), true);
        }

        if (imageWriteRepository.countByProductId(productId) >= MAX_IMAGES) {
            throw new ApiException(ErrorCode.CONFLICT, "A product can have at most 9 images");
        }

        ensureStoredObject(objectKey, validated);
        // Register cleanup even when an existing, byte-identical object was
        // reused. The cleanup service checks the product row and the object-key
        // reference under the product lock, so it will not delete a file that a
        // successful retry has already committed.
        registerRollbackCleanup(actor, productId, objectKey);

        long imageId = idGenerator.nextId();
        int sortOrder = imageWriteRepository.nextSortOrder(productId);
        boolean cover = !imageWriteRepository.hasCover(productId);
        imageWriteRepository.insert(
                imageId,
                productId,
                LOCAL_PROVIDER,
                null,
                objectKey,
                safeOriginalFilename(file.getOriginalFilename()),
                validated.mimeType(),
                validated.size(),
                validated.width(),
                validated.height(),
                sortOrder,
                cover);
        imageWriteRepository.markPendingIfApproved(productId);

        auditLogService.recordProductImageUploaded(actor.id(), productId,
                "result=SUCCESS; imageId=" + imageId + "; sortOrder=" + sortOrder
                        + "; cover=" + cover + "; idempotencyKey=" + key);
        return new UploadResult(toManagedResponse(productId, new ProductImageWriteRepository.ImageRow(
                imageId, productId, LOCAL_PROVIDER, null, objectKey,
                validated.mimeType(), validated.size(), validated.width(), validated.height(),
                sortOrder, cover)), false);
    }

    @Transactional(readOnly = true)
    public List<ManagedProductImageResponse> list(AuthenticatedUser actor, Long productId) {
        ProductWriteRepository.LockedProduct product = productWriteRepository.findById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(product.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        return imageWriteRepository.findByProductId(product.id()).stream()
                .map(image -> toManagedResponse(productId, image))
                .toList();
    }

    @Transactional(readOnly = true)
    public ManagedImageContent preview(AuthenticatedUser actor, Long productId, Long imageId) {
        ProductWriteRepository.LockedProduct product = productWriteRepository.findById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(product.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        ProductImageWriteRepository.ImageRow image = imageWriteRepository
                .findByIdAndProductId(imageId, productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ProductImageStorage.StoredImageContent stored = imageStorage
                .load(image.storageProvider(), image.bucketName(), image.objectKey())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        String detected = ImageFormatDetector.detect(stored.bytes())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (image.mimeType() == null
                || !detected.equals(image.mimeType().trim().toLowerCase(Locale.ROOT))) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return new ManagedImageContent(stored.bytes(), detected);
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public List<ManagedProductImageResponse> reorder(AuthenticatedUser actor,
                                                    Long productId,
                                                    List<Long> imageIds) {
        ProductWriteRepository.LockedProduct product = requireWritableProduct(actor, productId);
        List<ProductImageWriteRepository.ImageRow> existing = imageWriteRepository.findByProductId(productId);
        if (existing.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Product has no images");
        }
        if (imageIds == null || imageIds.size() != existing.size()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "imageIds must contain every image of this product exactly once");
        }
        Set<Long> requested = new HashSet<>(imageIds);
        if (requested.size() != imageIds.size()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "imageIds contains duplicates");
        }
        Set<Long> current = new HashSet<>();
        existing.forEach(image -> current.add(image.id()));
        if (!requested.equals(current)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "imageIds contains an image that does not belong to this product");
        }

        // sort_order is UNSIGNED and unique per product. Shift all rows first,
        // then assign the final 0..n-1 sequence to avoid transient collisions.
        imageWriteRepository.shiftSortOrders(productId, 1_000_000);
        for (int i = 0; i < imageIds.size(); i++) {
            imageWriteRepository.updateSortOrder(imageIds.get(i), productId, i);
        }
        imageWriteRepository.markPendingIfApproved(productId);

        auditLogService.recordProductImageReordered(actor.id(), productId,
                "result=SUCCESS; order=" + imageIds);
        return imageWriteRepository.findByProductId(productId).stream()
                .map(image -> toManagedResponse(productId, image))
                .toList();
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public List<ManagedProductImageResponse> setCover(AuthenticatedUser actor,
                                                     Long productId,
                                                     Long imageId) {
        ProductWriteRepository.LockedProduct product = requireWritableProduct(actor, productId);
        imageWriteRepository.findByIdAndProductId(imageId, productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        imageWriteRepository.clearCover(productId);
        imageWriteRepository.setCover(imageId, productId);
        imageWriteRepository.markPendingIfApproved(productId);

        auditLogService.recordProductImageCoverChanged(actor.id(), productId,
                "result=SUCCESS; imageId=" + imageId);
        return imageWriteRepository.findByProductId(productId).stream()
                .map(image -> toManagedResponse(productId, image))
                .toList();
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public void delete(AuthenticatedUser actor, Long productId, Long imageId) {
        ProductWriteRepository.LockedProduct product = requireWritableProduct(actor, productId);
        ProductImageWriteRepository.ImageRow image = imageWriteRepository
                .findByIdAndProductId(imageId, productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        imageWriteRepository.delete(imageId, productId);
        if (image.cover()) {
            imageWriteRepository.promoteLowestSortAsCover(productId);
        }
        imageWriteRepository.markPendingIfApproved(productId);

        auditLogService.recordProductImageDeleted(actor.id(), productId,
                "result=SUCCESS; imageId=" + imageId + "; cover=" + image.cover());
        registerCommitCleanup(actor, productId, image.objectKey());
    }

    private ProductWriteRepository.LockedProduct requireWritableProduct(AuthenticatedUser actor,
                                                                        Long productId) {
        ProductWriteRepository.LockedProduct product = requireOwnedProduct(actor, productId);
        if (productAuditQueryRepository.hasOpenSubmission(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_AUDIT_LOCKED);
        }
        if (product.listingStatus() == ListingStatus.LISTED
                || product.listingStatus() == ListingStatus.SOLD) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Images cannot be changed while the product is LISTED or SOLD");
        }
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }
        return product;
    }

    private ProductWriteRepository.LockedProduct requireOwnedProduct(AuthenticatedUser actor,
                                                                     Long productId) {
        ProductWriteRepository.LockedProduct product = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(product.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        return product;
    }

    private boolean ensureStoredObject(String objectKey,
                                       ImageValidationService.ValidatedImage validated) {
        var existing = imageStorage.load(LOCAL_PROVIDER, null, objectKey);
        if (existing.isPresent()) {
            if (!sha256(existing.get().bytes()).equals(validated.sha256())) {
                throw new ApiException(ErrorCode.CONFLICT,
                        "Stored image object does not match the requested content");
            }
            return false;
        }
        try {
            imageStorage.store(objectKey, validated.bytes());
            return true;
        } catch (FileAlreadyExistsException ex) {
            var raced = imageStorage.load(LOCAL_PROVIDER, null, objectKey);
            if (raced.isPresent() && sha256(raced.get().bytes()).equals(validated.sha256())) {
                return false;
            }
            throw new ApiException(ErrorCode.CONFLICT,
                    "Image object key already exists with different content");
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Image storage is unavailable");
        }
    }

    private static String normalizeIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "Idempotency-Key header is required");
        }
        String key = idempotencyKey.trim();
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "Idempotency-Key must be a UUID");
        }
        return key.toLowerCase(Locale.ROOT);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private void registerRollbackCleanup(AuthenticatedUser actor, Long productId, String objectKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cleanupAfterFailure(actor.id(), productId, objectKey);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    cleanupAfterFailure(actor.id(), productId, objectKey);
                }
            }
        });
    }

    private void registerCommitCleanup(AuthenticatedUser actor, Long productId, String objectKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cleanupAfterCommit(actor.id(), productId, objectKey);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cleanupAfterCommit(actor.id(), productId, objectKey);
            }
        });
    }

    private void cleanupAfterFailure(Long actorId, Long productId, String objectKey) {
        imageCleanupService.deleteIfUnreferenced(actorId, productId, objectKey, "rollback cleanup failed");
    }

    private void cleanupAfterCommit(Long actorId, Long productId, String objectKey) {
        imageCleanupService.deleteIfUnreferenced(actorId, productId, objectKey, "post-commit file delete failed");
    }

    private ManagedProductImageResponse toManagedResponse(Long productId,
                                                          ProductImageWriteRepository.ImageRow image) {
        return new ManagedProductImageResponse(
                image.id(),
                "/api/products/" + productId + "/images/" + image.id(),
                "/api/my/products/" + productId + "/images/" + image.id() + "/content",
                image.mimeType(),
                image.widthPx(),
                image.heightPx(),
                image.sortOrder(),
                image.cover());
    }

    public record UploadResult(ManagedProductImageResponse image, boolean idempotentReplay) {
    }

    public record ManagedImageContent(byte[] bytes, String mimeType) {
    }

    private static String safeOriginalFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return null;
        }
        String normalized = originalFilename.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String base = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        base = base.replaceAll("[\\p{Cntrl}]", "").trim();
        if (base.isEmpty()) {
            return null;
        }
        return base.length() > 255 ? base.substring(0, 255) : base;
    }
}
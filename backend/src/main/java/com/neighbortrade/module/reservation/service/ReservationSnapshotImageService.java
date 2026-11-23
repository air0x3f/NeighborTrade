package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.repository.ProductImageWriteRepository;
import com.neighbortrade.module.product.service.ImageValidationService;
import com.neighbortrade.module.product.service.ProductImageStorage;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Copies product image bytes into immutable reservation-snapshot object keys.
 * The copy is deliberately performed before the snapshot image rows are
 * inserted; the caller owns the transaction and invokes cleanup on failure.
 */
@Service
public class ReservationSnapshotImageService {

    private static final String LOCAL_PROVIDER = "LOCAL";

    private final ProductImageStorage imageStorage;
    private final ImageValidationService validationService;

    public ReservationSnapshotImageService(ProductImageStorage imageStorage,
                                           ImageValidationService validationService) {
        this.imageStorage = imageStorage;
        this.validationService = validationService;
    }

    public CopiedImage copy(Long reservationId,
                            ProductImageWriteRepository.ImageRow source,
                            List<String> copiedObjectKeys) {
        if (!LOCAL_PROVIDER.equalsIgnoreCase(source.storageProvider())) {
            throw new ApiException(ErrorCode.RESERVATION_SNAPSHOT_FAILED,
                    "Unsupported source image storage provider");
        }
        ProductImageStorage.StoredImageContent content = imageStorage
                .load(source.storageProvider(), source.bucketName(), source.objectKey())
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_SNAPSHOT_FAILED,
                        "Product image content is unavailable"));
        ImageValidationService.ValidatedImage validated = validationService.validate(content.bytes());
        String sourceMime = source.mimeType() == null ? "" : source.mimeType().trim().toLowerCase(Locale.ROOT);
        if (!validated.mimeType().equals(sourceMime)) {
            throw new ApiException(ErrorCode.RESERVATION_SNAPSHOT_FAILED,
                    "Product image MIME type does not match its content");
        }

        String objectKey = "reservation-snapshots/" + reservationId + "/"
                + UUID.randomUUID() + "." + validated.extension().orElseThrow();
        // Register before publishing. LocalProductImageStorage can publish the
        // target and still throw while deleting its temporary file in finally;
        // in that case the target must remain in the compensation list.
        copiedObjectKeys.add(objectKey);
        try {
            imageStorage.store(objectKey, content.bytes());
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.RESERVATION_SNAPSHOT_FAILED,
                    "Reservation snapshot image could not be stored");
        }
        return new CopiedImage(
                objectKey,
                validated.mimeType(),
                content.bytes().length,
                validated.width(),
                validated.height(),
                source.sortOrder());
    }

    public record CopiedImage(
            String objectKey,
            String mimeType,
            long fileSizeBytes,
            int widthPx,
            int heightPx,
            int sortOrder
    ) {
    }
}
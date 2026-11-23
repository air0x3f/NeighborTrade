package com.neighbortrade.module.product.service;

import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.module.product.entity.ProductImage;
import com.neighbortrade.module.product.repository.ProductImageRepository;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.Locale;

@Service
public class ProductImageAccessService {

    private final ProductReadRepository productReadRepository;
    private final ProductImageRepository productImageRepository;
    private final CategoryService categoryService;
    private final ProductVisibilityPolicy visibilityPolicy;
    private final ProductImageStorage imageStorage;

    public ProductImageAccessService(ProductReadRepository productReadRepository,
                                     ProductImageRepository productImageRepository,
                                     CategoryService categoryService,
                                     ProductVisibilityPolicy visibilityPolicy,
                                     ProductImageStorage imageStorage) {
        this.productReadRepository = productReadRepository;
        this.productImageRepository = productImageRepository;
        this.categoryService = categoryService;
        this.visibilityPolicy = visibilityPolicy;
        this.imageStorage = imageStorage;
    }

    @Transactional(readOnly = true)
    public Optional<ImageContent> loadPublicImage(Long productId, Long imageId) {
        if (productId == null || productId <= 0 || imageId == null || imageId <= 0) {
            return Optional.empty();
        }

        ProductReadRepository.ProductVisibilityRow product = productReadRepository
                .findVisibility(productId)
                .orElse(null);
        if (product == null) {
            return Optional.empty();
        }

        Set<Long> publicCategoryIds = categoryService.getPublicCategoryIds();
        boolean categoryPublic = product.categoryActive() && publicCategoryIds.contains(product.categoryId());
        boolean visible = visibilityPolicy.isPubliclyVisible(
                new ProductVisibilityPolicy.ProductVisibilitySnapshot(
                        product.auditStatus(),
                        product.listingStatus(),
                        product.sellerStatus(),
                        categoryPublic,
                        product.hasCompletedReservation()));
        if (!visible) {
            return Optional.empty();
        }

        ProductImage image = productImageRepository.findByIdAndProductId(imageId, productId)
                .orElse(null);
        if (image == null || image.getMimeType() == null) {
            return Optional.empty();
        }

        return imageStorage.load(image.getStorageProvider(), image.getBucketName(), image.getObjectKey())
                .flatMap(stored -> {
                    String detected = ImageFormatDetector.detect(stored.bytes()).orElse(null);
                    String declared = image.getMimeType().trim().toLowerCase(Locale.ROOT);
                    if (detected == null || !detected.equals(declared)) {
                        return Optional.empty();
                    }
                    return Optional.of(new ImageContent(stored.bytes(), detected));
                });
    }

    public record ImageContent(byte[] bytes, String mimeType) {
    }
}
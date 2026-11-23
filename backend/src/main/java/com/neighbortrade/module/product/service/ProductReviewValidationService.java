package com.neighbortrade.module.product.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.repository.ProductImageWriteRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Reuses the existing product/image validation rules at the workflow boundary.
 * It is intentionally read-only; callers must already hold the product row lock.
 */
@Service
public class ProductReviewValidationService {

    private final ProductImageWriteRepository imageWriteRepository;
    private final ProductImageStorage imageStorage;
    private final ImageValidationService imageValidationService;
    private final CategoryService categoryService;

    public ProductReviewValidationService(ProductImageWriteRepository imageWriteRepository,
                                          ProductImageStorage imageStorage,
                                          ImageValidationService imageValidationService,
                                          CategoryService categoryService) {
        this.imageWriteRepository = imageWriteRepository;
        this.imageStorage = imageStorage;
        this.imageValidationService = imageValidationService;
        this.categoryService = categoryService;
    }

    public void validateForSubmission(ProductWriteRepository.LockedProduct product) {
        validateProductFields(product);
        if (!categoryService.getPublicCategoryIds().contains(product.categoryId())) {
            throw invalid("product category is not active");
        }
        List<ProductImageWriteRepository.ImageRow> images =
                imageWriteRepository.findByProductId(product.id());
        if (images.isEmpty()) {
            throw invalid("product must have at least one valid image before audit submission");
        }
        for (ProductImageWriteRepository.ImageRow image : images) {
            validateImage(image);
        }
    }

    public void validateForListing(ProductWriteRepository.LockedProduct product) {
        validateProductFields(product);
        if (!categoryService.getPublicCategoryIds().contains(product.categoryId())) {
            throw invalid("product category is not active");
        }
        List<ProductImageWriteRepository.ImageRow> images =
                imageWriteRepository.findByProductId(product.id());
        if (images.isEmpty()) {
            throw invalid("product must have at least one image before listing");
        }
        ProductImageWriteRepository.ImageRow cover = images.stream()
                .filter(ProductImageWriteRepository.ImageRow::cover)
                .findFirst()
                .orElseThrow(() -> invalid("product must have a valid cover image before listing"));
        validateImage(cover);
    }

    private void validateProductFields(ProductWriteRepository.LockedProduct product) {
        if (product.title() == null || product.title().isBlank()
                || product.title().length() > 200) {
            throw invalid("title is invalid");
        }
        if (product.description() == null || product.description().isBlank()) {
            throw invalid("description is required");
        }
        if (product.price() == null || product.price().compareTo(BigDecimal.ZERO) < 0) {
            throw invalid("price is invalid");
        }
        if (product.conditionCode() == null) {
            throw invalid("conditionCode is required");
        }
        if (!isRegion(product.provinceCode())
                || !isRegion(product.cityCode())
                || !isRegion(product.districtCode())) {
            throw invalid("region codes must be six digits");
        }
        if (product.locationText() == null || product.locationText().isBlank()
                || product.locationText().length() > 255) {
            throw invalid("locationText is invalid");
        }
    }

    private void validateImage(ProductImageWriteRepository.ImageRow image) {
        ProductImageStorage.StoredImageContent stored = imageStorage
                .load(image.storageProvider(), image.bucketName(), image.objectKey())
                .orElseThrow(() -> invalid("product image content is missing or unreadable"));
        ImageValidationService.ValidatedImage validated;
        try {
            validated = imageValidationService.validate(stored.bytes());
        } catch (ApiException ex) {
            throw invalid("product image is not a valid JPEG or PNG");
        }
        if (image.mimeType() == null
                || !validated.mimeType().equalsIgnoreCase(image.mimeType().trim())) {
            throw invalid("product image MIME type does not match its content");
        }
    }

    private static boolean isRegion(String value) {
        return value != null && value.trim().matches("\\d{6}");
    }

    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, message);
    }
}
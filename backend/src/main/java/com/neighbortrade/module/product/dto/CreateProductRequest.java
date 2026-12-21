package com.neighbortrade.module.product.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.neighbortrade.module.product.entity.ConditionCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Seller-writable product fields only. id, sellerId, auditStatus, listingStatus
 * and availability are intentionally absent.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CreateProductRequest(
        @NotNull @Positive
        Long categoryId,

        @NotBlank @Size(max = 200)
        String title,

        @NotBlank @Size(max = 10000)
        String description,

        @NotNull
        @DecimalMin(value = "0.00")
        @Digits(integer = 8, fraction = 2)
        BigDecimal price,

        @NotNull
        ConditionCode conditionCode,

        @Size(max = 5000)
        String defects,

        @Size(max = 5000)
        String usageDescription,

        @Size(max = 5000)
        String repairHistory,

        @NotBlank @Pattern(regexp = "\\d{6}")
        String provinceCode,

        @NotBlank @Pattern(regexp = "\\d{6}")
        String cityCode,

        @NotBlank @Pattern(regexp = "\\d{6}")
        String districtCode,

        @NotBlank @Size(max = 255)
        String locationText
,
        String intentType, String exchangeTerms,
        boolean negotiable, boolean bundleOffer, BigDecimal minOffer, String offerNote, @jakarta.validation.constraints.Pattern(regexp="ANY|MAIL|MEET") String deliveryMode, Long spaceId, Boolean membersOnly, java.time.Instant graduationUntil
) {
    public CreateProductRequest(Long categoryId, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText , String intentType, String exchangeTerms, boolean negotiable, boolean bundleOffer, BigDecimal minOffer, String offerNote, String deliveryMode) {this(categoryId, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, intentType, exchangeTerms, negotiable, bundleOffer, minOffer, offerNote,deliveryMode,null,null,null);}
    public CreateProductRequest(Long categoryId, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText , String intentType, String exchangeTerms, boolean negotiable, boolean bundleOffer, BigDecimal minOffer, String offerNote) {
        this(categoryId, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, intentType, exchangeTerms, negotiable, bundleOffer, minOffer, offerNote, null);
    }
    public CreateProductRequest(Long categoryId, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText , String intentType, String exchangeTerms) {
        this(categoryId, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, intentType, exchangeTerms, false,false,null,null);
    }

    public CreateProductRequest(Long categoryId, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText) { this(categoryId, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, "SALE", null); }

}
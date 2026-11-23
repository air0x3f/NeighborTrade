package com.neighbortrade.module.product.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "seller_id", nullable = false)
    private Long sellerId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_code", nullable = false, length = 20)
    private ConditionCode conditionCode;

    @Column(name = "defects", columnDefinition = "TEXT")
    private String defects;

    @Column(name = "usage_description", columnDefinition = "TEXT")
    private String usageDescription;

    @Column(name = "repair_history", columnDefinition = "TEXT")
    private String repairHistory;

    @Column(name = "province_code", nullable = false, length = 6, columnDefinition = "CHAR(6)")
    private String provinceCode;

    @Column(name = "city_code", nullable = false, length = 6, columnDefinition = "CHAR(6)")
    private String cityCode;

    @Column(name = "district_code", nullable = false, length = 6, columnDefinition = "CHAR(6)")
    private String districtCode;

    @Column(name = "location_text", nullable = false, length = 255)
    private String locationText;

    @Enumerated(EnumType.STRING)
    @Column(name = "audit_status", nullable = false, length = 20)
    private AuditStatus auditStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "listing_status", nullable = false, length = 20)
    private ListingStatus listingStatus;

    @Column(name = "published_at", precision = 3)
    private LocalDateTime publishedAt;

    @Column(name = "delisted_at", precision = 3)
    private LocalDateTime delistedAt;

    @Column(name = "created_at", precision = 3, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", precision = 3, insertable = false, updatable = false)
    private LocalDateTime updatedAt;

    @Column(name="intent_type",nullable=false,length=16)
    private String intentType="SALE";
    @Column(name="exchange_terms",length=2000)
    private String exchangeTerms;
    public String getIntentType(){return intentType;}
    public void setIntentType(String value){intentType=value;}
    public String getExchangeTerms(){return exchangeTerms;}
    public void setExchangeTerms(String value){exchangeTerms=value;}
    public Product() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public ConditionCode getConditionCode() {
        return conditionCode;
    }

    public void setConditionCode(ConditionCode conditionCode) {
        this.conditionCode = conditionCode;
    }

    public String getDefects() {
        return defects;
    }

    public void setDefects(String defects) {
        this.defects = defects;
    }

    public String getUsageDescription() {
        return usageDescription;
    }

    public void setUsageDescription(String usageDescription) {
        this.usageDescription = usageDescription;
    }

    public String getRepairHistory() {
        return repairHistory;
    }

    public void setRepairHistory(String repairHistory) {
        this.repairHistory = repairHistory;
    }

    public String getProvinceCode() {
        return provinceCode;
    }

    public void setProvinceCode(String provinceCode) {
        this.provinceCode = provinceCode;
    }

    public String getCityCode() {
        return cityCode;
    }

    public void setCityCode(String cityCode) {
        this.cityCode = cityCode;
    }

    public String getDistrictCode() {
        return districtCode;
    }

    public void setDistrictCode(String districtCode) {
        this.districtCode = districtCode;
    }

    public String getLocationText() {
        return locationText;
    }

    public void setLocationText(String locationText) {
        this.locationText = locationText;
    }

    public AuditStatus getAuditStatus() {
        return auditStatus;
    }

    public void setAuditStatus(AuditStatus auditStatus) {
        this.auditStatus = auditStatus;
    }

    public ListingStatus getListingStatus() {
        return listingStatus;
    }

    public void setListingStatus(ListingStatus listingStatus) {
        this.listingStatus = listingStatus;
    }

    public LocalDateTime getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(LocalDateTime publishedAt) {
        this.publishedAt = publishedAt;
    }

    public LocalDateTime getDelistedAt() {
        return delistedAt;
    }

    public void setDelistedAt(LocalDateTime delistedAt) {
        this.delistedAt = delistedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
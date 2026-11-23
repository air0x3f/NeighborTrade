package com.neighbortrade.module.product.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "product_audits")
public class ProductAudit {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "auditor_id", nullable = false)
    private Long auditorId;

    @Column(name = "audit_round", nullable = false)
    private Integer auditRound;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 20)
    private AuditDecision decision;

    @Column(name = "audit_note", length = 1000)
    private String auditNote;

    @Column(name = "product_updated_at", nullable = false, precision = 3)
    private LocalDateTime productUpdatedAt;

    @Column(name = "decided_at", nullable = false, precision = 3)
    private LocalDateTime decidedAt;

    @Column(name = "created_at", nullable = false, precision = 3, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    public ProductAudit() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public Long getAuditorId() {
        return auditorId;
    }

    public void setAuditorId(Long auditorId) {
        this.auditorId = auditorId;
    }

    public Integer getAuditRound() {
        return auditRound;
    }

    public void setAuditRound(Integer auditRound) {
        this.auditRound = auditRound;
    }

    public AuditDecision getDecision() {
        return decision;
    }

    public void setDecision(AuditDecision decision) {
        this.decision = decision;
    }

    public String getAuditNote() {
        return auditNote;
    }

    public void setAuditNote(String auditNote) {
        this.auditNote = auditNote;
    }

    public LocalDateTime getProductUpdatedAt() {
        return productUpdatedAt;
    }

    public void setProductUpdatedAt(LocalDateTime productUpdatedAt) {
        this.productUpdatedAt = productUpdatedAt;
    }

    public LocalDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(LocalDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
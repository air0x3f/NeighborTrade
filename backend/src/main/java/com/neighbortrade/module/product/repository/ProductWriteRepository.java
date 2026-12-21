package com.neighbortrade.module.product.repository;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.entity.ListingStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Minimal JDBC write boundary for the product row.
 *
 * <p>The lock query is intentionally the first database statement in the
 * update transaction. It follows the documented products -> reservations
 * protocol and avoids relying on a stale JPA persistence-context instance.</p>
 */
@Repository
public class ProductWriteRepository {

    public void assignSpace(long product,long actor,Long space,Boolean exclusive,java.time.Instant deadline) {
        if(space==null && exclusive==null && deadline==null)return;
        if(space!=null && space>0){
            if(jdbcTemplate.queryForList("SELECT s.id FROM local_spaces s JOIN space_members m ON m.space_id=s.id WHERE s.id=? AND s.active AND m.user_id=? AND m.state='JOINED' FOR SHARE",Long.class,space,actor).isEmpty())
                throw new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.FORBIDDEN);
        }else space=null;
        if((space==null && (Boolean.TRUE.equals(exclusive)||deadline!=null)) || (deadline!=null && (!deadline.isAfter(java.time.Instant.now()) || deadline.isAfter(java.time.Instant.now().plusSeconds(90L*86400)))))
            throw new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.VALIDATION_ERROR);
        jdbcTemplate.update("UPDATE products SET space_id=?,members_only=?,graduation_until=? WHERE id=?",space,Boolean.TRUE.equals(exclusive),deadline==null?null:java.time.LocalDateTime.ofInstant(deadline,java.time.ZoneOffset.UTC),product);
    }

    private final JdbcTemplate jdbcTemplate;

    public ProductWriteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<LockedProduct> findById(Long productId) {
        List<LockedProduct> rows = jdbcTemplate.query("""
                SELECT id, seller_id, category_id, title, description, price,
                       condition_code, defects, usage_description, repair_history,
                       province_code, city_code, district_code, location_text,
                       audit_status, listing_status, updated_at
                FROM products
                WHERE id = ?
                """, this::mapLockedProduct, productId);
        return rows.stream().findFirst();
    }

    public Optional<LockedProduct> lockById(Long productId) {
        List<LockedProduct> rows = jdbcTemplate.query("""
                SELECT id, seller_id, category_id, title, description, price,
                       condition_code, defects, usage_description, repair_history,
                       province_code, city_code, district_code, location_text,
                       audit_status, listing_status, updated_at
                FROM products
                WHERE id = ?
                FOR UPDATE
                """, this::mapLockedProduct, productId);
        return rows.stream().findFirst();
    }

    public void updateAuditStatus(Long productId, AuditStatus auditStatus) {
        int updated = jdbcTemplate.update("""
                UPDATE products
                SET trade_version=trade_version+1,audit_status = ?, updated_at = UTC_TIMESTAMP(3)
                WHERE id = ?
                """, auditStatus.name(), productId);
        requireOne(updated);
    }

    public void configure(long id, boolean enabled,boolean bundle,BigDecimal floor,String note,String intent,BigDecimal price,String deliveryMode) {
        if(deliveryMode!=null) jdbcTemplate.update("UPDATE products SET delivery_mode=? WHERE id=?",deliveryMode,id);
        if (enabled && (!"SALE".equals(intent) || price.signum()<=0 || note!=null && note.length()>240
            || floor!=null && (floor.signum()<=0 || floor.scale()>2 || floor.compareTo(price)>0))) {
            throw new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.VALIDATION_ERROR);
        }
        if(enabled) jdbcTemplate.update("UPDATE products SET negotiable=1,bundle_offer=?,min_offer=?,offer_note=? WHERE id=?",bundle,floor,note,id);
    }

    public void listProduct(Long productId) {
        int updated = jdbcTemplate.update("""
                UPDATE products
                SET trade_version=trade_version+1,listing_status = 'LISTED',
                    published_at = UTC_TIMESTAMP(3),
                    delisted_at = NULL,
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ?
                """, productId);
        requireOne(updated);
        jdbcTemplate.update("INSERT INTO listing_prices(product_id,revision,price) SELECT id,trade_version,price FROM products WHERE id=?",productId);
    }

    public void delistProduct(Long productId) {
        int updated = jdbcTemplate.update("""
                UPDATE products
                SET trade_version=trade_version+1,listing_status = 'DELISTED',
                    delisted_at = UTC_TIMESTAMP(3),
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ?
                """, productId);
        requireOne(updated);
    }

    /** Caller holds product/reservation locks and commits this with COMPLETED. */
    public void markSold(Long productId) {
        requireOne(jdbcTemplate.update("""
                UPDATE products SET trade_version=trade_version+1,listing_status='SOLD',updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND listing_status='LISTED'
                """, productId));
    }

    private static void requireOne(int updated) {
        if (updated != 1) {
            throw new IllegalStateException("Expected exactly one product row update");
        }
    }

    public void updateContent(LockedProduct current,
                              Long categoryId,
                              String title,
                              String description,
                              BigDecimal price,
                              ConditionCode conditionCode,
                              String defects,
                              String usageDescription,
                              String repairHistory,
                              String provinceCode,
                              String cityCode,
                              String districtCode,
                              String locationText,
                              AuditStatus auditStatus, String intentType, String exchangeTerms) {
        int updated = jdbcTemplate.update("""
                UPDATE products
                SET trade_version=trade_version+1,negotiable=0,bundle_offer=0,min_offer=NULL,offer_note=NULL,category_id = ?,
                    title = ?,
                    description = ?,
                    price = ?,
                    condition_code = ?,
                    defects = ?,
                    usage_description = ?,
                    repair_history = ?,
                    province_code = ?,
                    city_code = ?,
                    district_code = ?,
                    location_text = ?,
                    audit_status = ?,
                    intent_type = ?,
                    exchange_terms = ?,
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ?
                """, categoryId, title, description, price, conditionCode.name(), defects,
                usageDescription, repairHistory, provinceCode, cityCode, districtCode,
                locationText, auditStatus.name(), intentType, exchangeTerms, current.id());
        if (updated != 1) {
            throw new IllegalStateException("Expected exactly one product row update");
        }
    }

    private LockedProduct mapLockedProduct(ResultSet rs, int rowNum) throws SQLException {
        return new LockedProduct(
                rs.getLong("id"),
                rs.getLong("seller_id"),
                rs.getLong("category_id"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getBigDecimal("price"),
                ConditionCode.valueOf(rs.getString("condition_code")),
                rs.getString("defects"),
                rs.getString("usage_description"),
                rs.getString("repair_history"),
                rs.getString("province_code"),
                rs.getString("city_code"),
                rs.getString("district_code"),
                rs.getString("location_text"),
                AuditStatus.valueOf(rs.getString("audit_status")),
                ListingStatus.valueOf(rs.getString("listing_status")),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    public record LockedProduct(
            Long id,
            Long sellerId,
            Long categoryId,
            String title,
            String description,
            BigDecimal price,
            ConditionCode conditionCode,
            String defects,
            String usageDescription,
            String repairHistory,
            String provinceCode,
            String cityCode,
            String districtCode,
            String locationText,
            AuditStatus auditStatus,
            ListingStatus listingStatus,
            LocalDateTime updatedAt
    ) {
    }
}

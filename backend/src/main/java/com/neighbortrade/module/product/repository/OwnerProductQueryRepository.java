package com.neighbortrade.module.product.repository;

import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.dto.OwnedProductSummaryResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Repository
public class OwnerProductQueryRepository {
    private final JdbcTemplate jdbc;
    public OwnerProductQueryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public PageResponse<OwnedProductSummaryResponse> page(Long seller, int page, int size) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=?", Long.class, seller);
        var rows = jdbc.query("""
                SELECT p.id,p.title,p.price,c.name AS category_name,p.audit_status,p.listing_status,
                       p.created_at,p.updated_at,i.id AS cover_id,
                       EXISTS(SELECT 1 FROM reservations r WHERE r.active_product_id=p.id) AS occupied
                FROM products p JOIN categories c ON c.id=p.category_id
                LEFT JOIN product_images i ON i.product_id=p.id AND i.is_cover=1
                WHERE p.seller_id=? ORDER BY p.created_at DESC,p.id DESC LIMIT ? OFFSET ?
                """, (r,n) -> new OwnedProductSummaryResponse(r.getLong("id"), r.getString("title"), r.getBigDecimal("price"),
                r.getString("category_name"), r.getString("audit_status"), r.getString("listing_status"),
                r.getBoolean("occupied") ? "RESERVED" : "FREE",
                r.getObject("cover_id", Long.class) == null ? null : "/api/my/products/" + r.getLong("id") + "/images/" + r.getLong("cover_id") + "/content",
                r.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                r.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)), seller, size, (long) page * size);
        return PageResponse.of(rows, page, size, total == null ? 0 : total);
    }
}

package com.neighbortrade.module.product.repository;

import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.module.product.dto.PublicProductSummaryResponse;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.domain.AvailabilityFilter;
import com.neighbortrade.module.product.domain.PublicProductQuery;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public class ProductReadRepository {

    private static final String ACTIVE_RESERVATION_EXISTS = """
            EXISTS (
                SELECT 1 FROM reservations r
                WHERE r.product_id = p.id
                  AND r.status IN (:activeStatuses)
            )
            """;

    private static final String COMPLETED_RESERVATION_EXISTS = """
            EXISTS (
                SELECT 1 FROM reservations completed_r
                WHERE completed_r.product_id = p.id
                  AND completed_r.status = 'COMPLETED'
            )
            """;

    // One row per completed sale, including unrated sales. Only the buyer's valid
    // review contributes to ratings (unique reservation_id + reviewer_id).
    private static final String SELLER_STATS = """
            COUNT(*) AS seller_completed_count,
            ROUND(AVG(r.rating), 1) AS seller_average_rating,
            ROUND(100 * SUM(r.rating >= 4) / NULLIF(COUNT(r.id), 0)) AS seller_positive_rate
            FROM reservations rv
            JOIN products sold ON sold.id = rv.product_id AND sold.listing_status = 'SOLD'
                              AND sold.seller_id = rv.seller_id
            LEFT JOIN reviews r ON r.reservation_id = rv.id AND r.reviewer_id = rv.buyer_id
                               AND r.reviewee_id = rv.seller_id AND r.created_at >= rv.closed_at AND NOT EXISTS(SELECT 1 FROM review_windows w WHERE w.reservation_id=r.reservation_id AND w.unlocked_at IS NULL)
            WHERE rv.status = 'COMPLETED'
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ProductReadRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public PageResponse<PublicProductSummaryResponse> findPublicPage(
            PublicProductQuery query, Set<Long> publicCategoryIds) {
        if (publicCategoryIds.isEmpty()) {
            return PageResponse.of(List.of(), query.page(), query.size(), 0);
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("publicCategoryIds", publicCategoryIds)
                .addValue("activeStatuses", ReservationStatus.occupyingCodes())
                .addValue("limit", query.size())
                .addValue("offset", (long) query.page() * query.size());

        String baseFrom = """
                 FROM products p
                 JOIN users s ON s.id = p.seller_id
                 JOIN categories c ON c.id = p.category_id
                """;

        StringBuilder where = new StringBuilder()
                .append(" WHERE ")
                .append(ProductVisibilityPolicy.visible())
                .append(" AND p.category_id IN (:publicCategoryIds)");

        appendFilters(where, params, query);
        if(query.deliveryMode()!=null) {
            where.append(" AND p.delivery_mode IN ('ANY',:deliveryMode)");
            params.addValue("deliveryMode",query.deliveryMode());
        }
        if(query.negotiable()) where.append(" AND p.negotiable=1");
        if(query.intentType()!=null) {where.append(" AND p.intent_type=:intentType");params.addValue("intentType",query.intentType());}

        String select = """
                SELECT p.id, p.seller_id,
                       p.title,
                       LEFT(p.description, 240) AS description_summary,
                       p.price,p.negotiable,p.bundle_offer,p.trade_version,p.intent_type,p.exchange_terms,
                       p.condition_code,
                       LEFT(p.defects, 160) AS defects_summary,
                       p.province_code,
                       p.city_code,
                       p.district_code,
                       p.location_text,
                       p.category_id,
                       c.name AS category_name,
                       pi.id AS cover_image_id,
                       pi.width_px AS cover_width_px,
                       pi.height_px AS cover_height_px,
                       p.published_at,
                       CASE WHEN %s THEN 'RESERVED' ELSE 'FREE' END AS availability
                """.formatted(ACTIVE_RESERVATION_EXISTS);

        String pageSql = select
                + baseFrom
                + " LEFT JOIN product_images pi ON pi.product_id = p.id AND pi.is_cover = 1"
                + where
                + " ORDER BY " + orderBy(query.sort())
                + " LIMIT :limit OFFSET :offset";

        // Paginate before aggregating. Repeated sellers on a page share the same stats.
        String dataSql = """
                WITH product_page AS (%s),
                stats AS (
                    SELECT rv.seller_id, %s
                    AND rv.seller_id IN (SELECT seller_id FROM product_page)
                    GROUP BY rv.seller_id
                )
                SELECT p.*, COALESCE(stats.seller_completed_count, 0) AS seller_completed_count,
                       stats.seller_average_rating, stats.seller_positive_rate
                FROM product_page p LEFT JOIN stats ON stats.seller_id = p.seller_id
                ORDER BY %s
                """.formatted(pageSql, SELLER_STATS, orderBy(query.sort()));

        List<PublicProductSummaryResponse> content = jdbcTemplate.query(
                dataSql, params, new PublicProductSummaryRowMapper());

        // A short page proves the total unless the offset is past the end.
        long offset = (long) query.page() * query.size();
        long totalElements;
        if (content.size() < query.size() && (offset == 0 || !content.isEmpty())) {
            totalElements = offset + content.size();
        } else {
            totalElements = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*)" + baseFrom + where, params, Long.class);
        }
        return PageResponse.of(content, query.page(), query.size(), totalElements);
    }

    public java.util.Map<String,Object> pricing(long id, boolean owner) {
        return jdbcTemplate.queryForMap("SELECT space_id AS spaceId,members_only AS membersOnly,graduation_until AS graduationUntil,delivery_mode AS deliveryMode,negotiable,bundle_offer AS bundleOffer,trade_version AS tradeVersion,offer_note AS offerNote"
            + (owner ? ",min_offer AS minOffer" : "") + " FROM products WHERE id=:id", java.util.Map.of("id",id));
    }

    public record SellerStats(long completedCount, BigDecimal averageRating, Integer positiveRate) {}

    public SellerStats findSellerStats(Long sellerId) {
        return jdbcTemplate.queryForObject("SELECT " + SELLER_STATS + " AND rv.seller_id = :sellerId",
                new MapSqlParameterSource("sellerId", sellerId),
                (rs, n) -> new SellerStats(rs.getLong("seller_completed_count"),
                        rs.getBigDecimal("seller_average_rating"), nullableInteger(rs, "seller_positive_rate")));
    }

    public Optional<ProductDetailRow> findDetail(Long productId) {
        return detail(productId,ProductVisibilityPolicy.scope());
    }
    /** Caller must check ownership or an audit role before returning private rows. */
    public Optional<ProductDetailRow> internalDetail(Long productId) {
        return detail(productId,"1=1");
    }
    private Optional<ProductDetailRow> detail(Long productId,String scope) {
        String sql = """
                SELECT p.id,
                       p.seller_id,
                       s.display_name AS seller_display_name,
                       s.status AS seller_status,
                       p.category_id,
                       c.category_code,
                       c.name AS category_name,
                       c.is_active AS category_active,
                       p.title,
                       p.description,
                       p.price,p.negotiable,p.bundle_offer,p.trade_version,p.intent_type,p.exchange_terms,
                       p.condition_code,
                       p.defects,
                       p.usage_description,
                       p.repair_history,
                       p.province_code,
                       p.city_code,
                       p.district_code,
                       p.location_text,
                       p.audit_status,
                       p.listing_status,
                       p.published_at,
                       p.delisted_at,
                       p.created_at,
                       p.updated_at,
                       CASE WHEN %s THEN 1 ELSE 0 END AS has_active_reservation,
                       CASE WHEN %s THEN 1 ELSE 0 END AS has_completed_reservation
                FROM products p
                JOIN users s ON s.id = p.seller_id
                JOIN categories c ON c.id = p.category_id
                WHERE p.id = :productId AND %s
                """.formatted(ACTIVE_RESERVATION_EXISTS, COMPLETED_RESERVATION_EXISTS, scope);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("productId", productId)
                .addValue("activeStatuses", ReservationStatus.occupyingCodes());

        List<ProductDetailRow> rows = jdbcTemplate.query(sql, params, new ProductDetailRowMapper());
        return rows.stream().findFirst();
    }

    public Optional<ProductVisibilityRow> findVisibility(Long productId) {
        String sql = """
                SELECT p.id,
                       p.category_id,
                       p.audit_status,
                       p.listing_status,
                       s.status AS seller_status,
                       c.is_active AS category_active,
                       CASE WHEN %s THEN 1 ELSE 0 END AS has_active_reservation,
                       CASE WHEN %s THEN 1 ELSE 0 END AS has_completed_reservation
                FROM products p
                JOIN users s ON s.id = p.seller_id
                JOIN categories c ON c.id = p.category_id
                WHERE p.id = :productId AND %s
                """.formatted(ACTIVE_RESERVATION_EXISTS, COMPLETED_RESERVATION_EXISTS, ProductVisibilityPolicy.scope());

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("productId", productId)
                .addValue("activeStatuses", ReservationStatus.occupyingCodes());
        List<ProductVisibilityRow> rows = jdbcTemplate.query(sql, params, (rs, rowNum) ->
                new ProductVisibilityRow(
                        rs.getLong("id"),
                        rs.getLong("category_id"),
                        AuditStatus.valueOf(rs.getString("audit_status")),
                        ListingStatus.valueOf(rs.getString("listing_status")),
                        UserStatus.valueOf(rs.getString("seller_status")),
                        rs.getBoolean("category_active"),
                        rs.getBoolean("has_active_reservation"),
                        rs.getBoolean("has_completed_reservation")));
        return rows.stream().findFirst();
    }

    private static void appendFilters(StringBuilder where,
                                      MapSqlParameterSource params,
                                      PublicProductQuery query) {
        if (query.minPrice() != null) {
            where.append(" AND p.price >= :minPrice");
            params.addValue("minPrice", query.minPrice());
        }
        if (query.maxPrice() != null) {
            where.append(" AND p.price <= :maxPrice");
            params.addValue("maxPrice", query.maxPrice());
        }
        if (query.publishedDays() != null) {
            java.time.LocalDateTime now = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);
            where.append(" AND p.published_at BETWEEN :since AND :now");
            params.addValue("since", now.minusDays(query.publishedDays())).addValue("now", now);
        }
        if (query.sellerId() != null) {
            where.append(" AND p.seller_id = :sellerId");
            params.addValue("sellerId", query.sellerId());
        }
        if (query.excludeProductId() != null) {
            where.append(" AND p.id <> :excludeProductId");
            params.addValue("excludeProductId", query.excludeProductId());
        }
        if (query.categoryId() != null) {
            where.append(" AND p.category_id = :categoryId");
            params.addValue("categoryId", query.categoryId());
        }
        if (query.keyword() != null && !query.keyword().isBlank()) {
            // ngram fulltext is the primary path; the LIKE fallback keeps short
            // or ngram-unfriendly user terms searchable without dropping the
            // database-side pagination/filtering boundary.
            where.append(" AND (MATCH(p.title, p.description) AGAINST (:keyword IN BOOLEAN MODE)")
                    .append(" OR p.title LIKE :keywordLike ESCAPE '!' OR p.description LIKE :keywordLike ESCAPE '!')");
            params.addValue("keyword", query.keyword().replaceAll("[^\\p{L}\\p{N} ]"," "));
            params.addValue("keywordLike", "%" + query.keyword().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        if (query.provinceCode() != null) {
            where.append(" AND p.province_code = :provinceCode");
            params.addValue("provinceCode", query.provinceCode());
        }
        if (query.cityCode() != null) {
            where.append(" AND p.city_code = :cityCode");
            params.addValue("cityCode", query.cityCode());
        }
        if (query.conditionCode() != null) {
            where.append(" AND p.condition_code = :conditionCode");
            params.addValue("conditionCode", query.conditionCode());
        }
        if (query.availability() == AvailabilityFilter.FREE) {
            where.append(" AND NOT ").append(ACTIVE_RESERVATION_EXISTS);
        } else if (query.availability() == AvailabilityFilter.RESERVED) {
            where.append(" AND ").append(ACTIVE_RESERVATION_EXISTS);
        }
    }

    private static String orderBy(String sort) {
        return switch (sort) {
            case "price_asc" -> "p.price ASC, p.id DESC";
            case "price_desc" -> "p.price DESC, p.id DESC";
            case "oldest" -> "p.published_at ASC, p.id ASC";
            default -> "p.published_at DESC, p.id DESC";
        };
    }

    private static LocalDateTime dateTime(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDateTime.class);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Integer nullableInteger(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value instanceof Number number ? number.intValue() : null;
    }

    private static final class PublicProductSummaryRowMapper implements RowMapper<PublicProductSummaryResponse> {
        @Override
        public PublicProductSummaryResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
            Long productId = rs.getLong("id");
            Long coverImageId = nullableLong(rs, "cover_image_id");
            String coverImageUrl = coverImageId == null
                    ? null
                    : "/api/products/" + productId + "/images/" + coverImageId;
            return new PublicProductSummaryResponse(
                    productId,
                    rs.getString("title"),
                    rs.getString("description_summary"),
                    rs.getBigDecimal("price"),
                    ConditionCode.valueOf(rs.getString("condition_code")),
                    rs.getString("defects_summary"),
                    rs.getString("province_code"),
                    rs.getString("city_code"),
                    rs.getString("district_code"),
                    rs.getString("location_text"),
                    rs.getLong("category_id"),
                    rs.getString("category_name"),
                    coverImageId,
                    coverImageUrl,
                    nullableInteger(rs, "cover_width_px"),
                    nullableInteger(rs, "cover_height_px"),
                    dateTime(rs, "published_at"),
                    Availability.valueOf(rs.getString("availability")),
                    rs.getString("intent_type"), rs.getString("exchange_terms"),
                    rs.getLong("seller_completed_count"), rs.getBigDecimal("seller_average_rating"),
                    nullableInteger(rs, "seller_positive_rate"),rs.getBoolean("negotiable"),rs.getBoolean("bundle_offer"),rs.getLong("trade_version"));
        }
    }

    private static final class ProductDetailRowMapper implements RowMapper<ProductDetailRow> {
        @Override
        public ProductDetailRow mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new ProductDetailRow(
                    rs.getLong("id"),
                    rs.getLong("seller_id"),
                    rs.getString("seller_display_name"),
                    UserStatus.valueOf(rs.getString("seller_status")),
                    rs.getLong("category_id"),
                    rs.getString("category_code"),
                    rs.getString("category_name"),
                    rs.getBoolean("category_active"),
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
                    dateTime(rs, "published_at"),
                    dateTime(rs, "delisted_at"),
                    dateTime(rs, "created_at"),
                    dateTime(rs, "updated_at"),
                    rs.getBoolean("has_active_reservation"),
                    rs.getBoolean("has_completed_reservation"), rs.getString("intent_type"),rs.getString("exchange_terms"));
        }
    }

    public record ProductVisibilityRow(
            Long id,
            Long categoryId,
            AuditStatus auditStatus,
            ListingStatus listingStatus,
            UserStatus sellerStatus,
            boolean categoryActive,
            boolean hasActiveReservation,
            boolean hasCompletedReservation
    ) {
    }

    public record ProductDetailRow(
            Long id,
            Long sellerId,
            String sellerDisplayName,
            UserStatus sellerStatus,
            Long categoryId,
            String categoryCode,
            String categoryName,
            boolean categoryActive,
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
            LocalDateTime publishedAt,
            LocalDateTime delistedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            boolean hasActiveReservation,
            boolean hasCompletedReservation
    ,
        String intentType, String exchangeTerms
) {
    public ProductDetailRow(Long id, Long sellerId, String sellerDisplayName, UserStatus sellerStatus, Long categoryId, String categoryCode, String categoryName, boolean categoryActive, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, AuditStatus auditStatus, ListingStatus listingStatus, LocalDateTime publishedAt, LocalDateTime delistedAt, LocalDateTime createdAt, LocalDateTime updatedAt, boolean hasActiveReservation, boolean hasCompletedReservation) { this(id, sellerId, sellerDisplayName, sellerStatus, categoryId, categoryCode, categoryName, categoryActive, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, auditStatus, listingStatus, publishedAt, delistedAt, createdAt, updatedAt, hasActiveReservation, hasCompletedReservation, "SALE", null); }

    }
    // Fixed public cohort. Never query offers, receipts, or member-only listings.
    public List<BigDecimal> publicPrices(long category, ConditionCode condition) {
        String sql = """
                WITH cohort AS (
                  SELECT p.price, p.seller_id FROM products p
                  JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id
                  WHERE %s AND NOT %s AND p.members_only=0
                  AND p.category_id=:category AND p.condition_code=:quality AND p.intent_type='SALE'
                  AND p.price BETWEEN 1 AND 100000 AND p.published_at BETWEEN UTC_TIMESTAMP() - INTERVAL 90 DAY AND UTC_TIMESTAMP()
                  AND LEFT(s.username,8)<>'demo_nt_' AND p.title NOT LIKE '%%演示%%'
                  LIMIT 1001
                )
                SELECT price FROM cohort WHERE EXISTS (
                  SELECT 1 FROM cohort HAVING COUNT(*) BETWEEN 10 AND 1000 AND COUNT(DISTINCT seller_id)>=5
                ) ORDER BY price
                """.formatted(ProductVisibilityPolicy.PUBLIC_VISIBILITY_SQL, ACTIVE_RESERVATION_EXISTS);
        return jdbcTemplate.queryForList(sql, new MapSqlParameterSource("category", category)
                .addValue("quality",condition.name()).addValue("activeStatuses",ReservationStatus.occupyingCodes()), BigDecimal.class);
    }
}

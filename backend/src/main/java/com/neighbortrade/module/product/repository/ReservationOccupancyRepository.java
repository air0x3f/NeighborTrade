package com.neighbortrade.module.product.repository;

import com.neighbortrade.common.contract.ReservationStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Read-only view of the V3 active-reservation slot. The product module never
 * writes reservations; the generated active_product_id column remains the
 * database source of truth.
 */
@Repository
public class ReservationOccupancyRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ReservationOccupancyRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean hasActiveReservation(Long productId) {
        String sql = """
                SELECT COUNT(*)
                FROM reservations
                WHERE product_id = :productId
                  AND status IN (:activeStatuses)
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("productId", productId)
                .addValue("activeStatuses", ReservationStatus.occupyingCodes());
        Integer count = jdbcTemplate.queryForObject(sql, params, Integer.class);
        return count != null && count > 0;
    }

    public Set<Long> findProductIdsWithActiveReservation(Collection<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) {
            return Set.of();
        }
        String sql = """
                SELECT DISTINCT product_id
                FROM reservations
                WHERE product_id IN (:productIds)
                  AND status IN (:activeStatuses)
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("productIds", productIds)
                .addValue("activeStatuses", ReservationStatus.occupyingCodes());
        List<Long> ids = jdbcTemplate.queryForList(sql, params, Long.class);
        return Set.copyOf(ids);
    }
}
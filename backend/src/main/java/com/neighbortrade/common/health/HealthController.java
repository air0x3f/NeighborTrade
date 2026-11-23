package com.neighbortrade.common.health;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.config.NeighborTradeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight application health endpoint with an explicit database probe.
 * Actuator's /actuator/health remains available for infrastructure checks.
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final JdbcTemplate jdbcTemplate;
    private final NeighborTradeProperties properties;

    public HealthController(JdbcTemplate jdbcTemplate, NeighborTradeProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<HealthStatus>> health() {
        boolean databaseUp;
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            databaseUp = result != null && result == 1;
        } catch (DataAccessException ex) {
            log.warn("Database health probe failed: {}", ex.getMessage());
            databaseUp = false;
        }

        if (!databaseUp) {
            return ResponseEntity.status(ErrorCode.SERVICE_UNAVAILABLE.status())
                    .body(ApiResponse.failure(ErrorCode.SERVICE_UNAVAILABLE, "Database connection is unavailable"));
        }

        HealthStatus status = new HealthStatus("UP", "UP", properties.getApiVersion());
        return ResponseEntity.ok(ApiResponse.success(status));
    }

    public record HealthStatus(String status, String database, String apiVersion) {
    }
}
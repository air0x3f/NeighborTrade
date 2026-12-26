package com.neighbortrade.module.user.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Set;
import java.util.HashSet;

/**
 * Read-only bridge to the frozen punishment schema. The full punishment
 * lifecycle is a later module; this query only answers whether an existing
 * effective punishment removes a business capability. Login and access to
 * notices/history remain available to restricted users.
 */
@Repository
public class AccountRestrictionRepository {

    private final JdbcTemplate jdbcTemplate;

    public AccountRestrictionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Set<String> activeScopes(Long userId) {
        return new HashSet<>(jdbcTemplate.queryForList("""
                SELECT 'CLOSING' FROM account_closures WHERE active_owner=?
                UNION
                SELECT DISTINCT scope_code
                FROM punishments p
                WHERE user_id = ?
                  AND status = 'ACTIVE'
                  AND punishment_type IN ('PERMANENT_BAN', 'TEMPORARY_SUSPENSION', 'FEATURE_RESTRICTION')
                  AND start_at <= UTC_TIMESTAMP(3)
                  AND (is_permanent = 1 OR end_at > UTC_TIMESTAMP(3))
                  AND NOT EXISTS (
                    SELECT 1 FROM punishment_suspension_requests pause
                    WHERE pause.punishment_id=p.id AND pause.status='ACTIVE'
                      AND pause.approved_start_at<=UTC_TIMESTAMP(3) AND pause.approved_end_at>UTC_TIMESTAMP(3)
                      AND p.scope_code IN ('LISTING','TRADING','COMMUNICATION')
                      AND JSON_CONTAINS(pause.scope_codes,JSON_QUOTE(p.scope_code))
                  )
                """, String.class, userId,userId));
    }
}

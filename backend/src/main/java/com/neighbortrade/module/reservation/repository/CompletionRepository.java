package com.neighbortrade.module.reservation.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Transitional version-bound completion receipts in the frozen append-only audit table. */
@Repository
public class CompletionRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    public CompletionRepository(JdbcTemplate jdbc, ObjectMapper mapper) { this.jdbc = jdbc; this.mapper = mapper; }

    public long latestCancellation(Long reservationId) {
        Long id = jdbc.queryForObject("SELECT COALESCE(MAX(id),0) FROM cancellation_requests WHERE reservation_id=?", Long.class, reservationId);
        return id == null ? 0 : id;
    }

    public boolean hasPendingCancellation(Long reservationId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM cancellation_requests WHERE reservation_id=? AND status='PENDING'", Integer.class, reservationId);
        return count != null && count > 0;
    }

    public List<Receipt> receipts(Long reservationId, String context, Long buyer, Long seller) {
        return jdbc.query("""
                SELECT actor_id,MIN(created_at) AS confirmed_at,COUNT(*) AS receipt_count
                FROM audit_logs WHERE business_type='RESERVATION' AND business_id=?
                AND action_type='RESERVATION_COMPLETION_CONFIRMED' AND actor_type='USER'
                AND actor_id IN (?,?)
                AND CASE WHEN JSON_VALID(summary) THEN JSON_UNQUOTE(JSON_EXTRACT(summary,'$.schemaVersion')) ELSE NULL END='1'
                AND CASE WHEN JSON_VALID(summary) THEN JSON_UNQUOTE(JSON_EXTRACT(summary,'$.context')) ELSE NULL END=?
                GROUP BY actor_id
                """, (rs,n) -> new Receipt(rs.getLong("actor_id"), rs.getObject("confirmed_at", LocalDateTime.class), rs.getInt("receipt_count")),
                reservationId, buyer, seller, context);
    }

    public void confirm(Long id, Long actor, Long reservationId, String context) {
        String summary;
        try { summary = mapper.writeValueAsString(Map.of("schemaVersion", 1, "context", context)); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Could not serialize completion receipt", exception); }
        audit(id, actor, reservationId, "RESERVATION_COMPLETION_CONFIRMED", summary);
    }

    public void audit(Long id, Long actor, Long reservationId, String action, String summary) {
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary,created_at)
                VALUES (?,'USER',?,?,'RESERVATION',?,?,UTC_TIMESTAMP(3))
                """, id, actor, action, reservationId, summary);
    }

    public record Receipt(Long actorId, LocalDateTime confirmedAt, int count) { }
}

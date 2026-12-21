package com.neighbortrade.module.reservation.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Persistence for the frozen V3/V6 cancellation schema. Callers own transactions and lock order. */
@Repository
public class CancellationRepository {
    private final JdbcTemplate jdbc;
    public CancellationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public LocalDateTime now() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)", LocalDateTime.class);
    }

    public Optional<Request> find(Long id) {
        return jdbc.query("SELECT * FROM cancellation_requests WHERE id=?", (r,n) -> new Request(
                r.getLong("id"), r.getLong("reservation_id"), r.getLong("requested_by"),
                r.getString("status"), r.getString("request_reason"), r.getObject("notice_notification_id", Long.class),
                r.getObject("reminded_24h_at", LocalDateTime.class), r.getObject("reminded_40h_at", LocalDateTime.class),
                r.getObject("escalated_at", LocalDateTime.class), r.getObject("responded_by", Long.class),
                r.getObject("responded_at", LocalDateTime.class), r.getObject("withdrawn_at", LocalDateTime.class),
                r.getString("resolution_note"), r.getObject("created_at", LocalDateTime.class)), id).stream().findFirst();
    }

    public Request lock(Long id) {
        jdbc.queryForList("SELECT id FROM cancellation_requests WHERE id=? FOR UPDATE", id);
        return find(id).orElseThrow(() -> new IllegalStateException("Cancellation association is missing"));
    }

    public List<Long> ids(Long reservationId) {
        return jdbc.queryForList("SELECT id FROM cancellation_requests WHERE reservation_id=? ORDER BY created_at DESC,id DESC", Long.class, reservationId);
    }

    public void create(Long id, Long reservationId, Long actorId, String reason) {
        jdbc.update("""
                INSERT INTO cancellation_requests(id,reservation_id,requested_by,reservation_status_before,request_reason)
                VALUES (?,?,?,'ACCEPTED',?)
                """, id, reservationId, actorId, reason);
        jdbc.update("UPDATE meet_proofs SET digest=NULL WHERE reservation_id=? AND consumed IS NULL",reservationId);
    }

    public Optional<Deadline> deadline(Long requestId, boolean lock) {
        return jdbc.query("""
                SELECT id,status,started_at,deadline_at,start_notification_id FROM case_deadlines
                WHERE case_type='CANCELLATION_REQUEST' AND case_id=? AND deadline_type='CANCELLATION_CONFIRMATION'
                """ + (lock ? " FOR UPDATE" : ""), (r,n) -> new Deadline(r.getLong("id"), r.getString("status"),
                r.getObject("started_at", LocalDateTime.class), r.getObject("deadline_at", LocalDateTime.class),
                r.getLong("start_notification_id")), requestId).stream().findFirst();
    }

    public void activate(Long deadlineId, Request request, Long notificationId, LocalDateTime sentAt) {
        requireOne(jdbc.update("UPDATE cancellation_requests SET notice_notification_id=? WHERE id=? AND notice_notification_id IS NULL", notificationId, request.id()));
        jdbc.update("""
                INSERT INTO case_deadlines(id,case_type,case_id,deadline_type,started_at,deadline_at,start_notification_id)
                VALUES (?,'CANCELLATION_REQUEST',?,'CANCELLATION_CONFIRMATION',?,?,?)
                """, deadlineId, request.id(), sentAt, sentAt.plusHours(48), notificationId);
    }

    public void transitionReservation(Long id, String from, String to, String reason) {
        requireOne(jdbc.update("""
                UPDATE reservations SET status=?,closed_at=CASE WHEN ?='CANCELLED' THEN UTC_TIMESTAMP(3) ELSE NULL END,
                close_reason=CASE WHEN ?='CANCELLED' THEN ? ELSE NULL END,updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND status=?
                """, to, to, to, reason, id, from));
    }

    public void resolve(Request request, Long actorId, String status, String note) {
        requireOne(jdbc.update("""
                UPDATE cancellation_requests SET status=?,responded_by=CASE WHEN ?='WITHDRAWN' THEN NULL ELSE ? END,
                responded_at=CASE WHEN ?='WITHDRAWN' THEN NULL ELSE UTC_TIMESTAMP(3) END,
                withdrawn_at=CASE WHEN ?='WITHDRAWN' THEN UTC_TIMESTAMP(3) ELSE NULL END,resolution_note=?
                WHERE id=? AND status='PENDING' AND escalated_at IS NULL
                """, status, status, actorId, status, status, note, request.id()));
    }

    public void finishDeadline(Long requestId, String status) {
        jdbc.update("""
                UPDATE case_deadlines SET status=?,completed_at=UTC_TIMESTAMP(3)
                WHERE case_type='CANCELLATION_REQUEST' AND case_id=?
                AND deadline_type='CANCELLATION_CONFIRMATION' AND status='PENDING'
                """, status, requestId);
    }

    public void escalate(Long requestId) {
        requireOne(jdbc.update("UPDATE cancellation_requests SET escalated_at=UTC_TIMESTAMP(3) WHERE id=? AND status='PENDING' AND escalated_at IS NULL", requestId));
        finishDeadline(requestId, "OVERDUE");
    }

    public void reminded(Long requestId, int hour, LocalDateTime sentAt) {
        if (hour != 24 && hour != 40) throw new IllegalArgumentException("Invalid reminder hour");
        jdbc.update("UPDATE cancellation_requests SET reminded_" + hour + "h_at=? WHERE id=? AND reminded_" + hour + "h_at IS NULL", sentAt, requestId);
    }

    public void audit(Long id, Long actor, Long requestId, String action, String summary) {
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary)
                VALUES (?,?,?,?, 'CANCELLATION_REQUEST',?,?)
                """, id, actor==null?"SYSTEM":"USER", actor, action, requestId, summary);
    }

    private static void requireOne(int rows) {
        if (rows != 1) throw new IllegalStateException("Cancellation state changed unexpectedly");
    }

    public record Request(Long id, Long reservationId, Long requestedBy, String status, String requestReason,
                          Long noticeNotificationId, LocalDateTime reminded24hAt, LocalDateTime reminded40hAt,
                          LocalDateTime escalatedAt, Long respondedBy, LocalDateTime respondedAt,
                          LocalDateTime withdrawnAt, String resolutionNote, LocalDateTime createdAt) { }
    public record Deadline(Long id, String status, LocalDateTime startedAt, LocalDateTime deadlineAt, Long notificationId) { }
}

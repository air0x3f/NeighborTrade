package com.neighbortrade.module.notification.repository;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ScheduledTaskRepository {

    private final JdbcTemplate jdbcTemplate;

    public ScheduledTaskRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Inserted inside the caller's business transaction. The unique idempotency
     * key makes a retry of the business transaction harmless.
     */
    public long insert(Long id,
                       String taskType,
                       String businessType,
                       Long businessId,
                       LocalDateTime scheduledAt,
                       String idempotencyKey) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO scheduled_tasks
                        (id, task_type, business_type, business_id, status,
                         scheduled_at, idempotency_key)
                    VALUES (?, ?, ?, ?, 'PENDING', ?, ?)
                    """, id, taskType, businessType, businessId, scheduledAt, idempotencyKey);
            return id;
        } catch (DuplicateKeyException ex) {
            Long existing = jdbcTemplate.queryForObject(
                    "SELECT id FROM scheduled_tasks WHERE idempotency_key = ?",
                    Long.class, idempotencyKey);
            TaskRow row=existing==null?null:findById(existing).orElse(null);
            if (row==null || !java.util.Objects.equals(row.taskType(),taskType)
                    || !java.util.Objects.equals(row.businessType(),businessType)
                    || !java.util.Objects.equals(row.businessId(),businessId)) {
                throw new IllegalStateException("Task idempotency association mismatch",ex);
            }
            return existing;
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<ClaimedTask> claimDue(String workerId, int leaseSeconds) {
        List<ClaimedTask> tasks = jdbcTemplate.query("""
                SELECT id, task_type, business_type, business_id,
                       attempt_count, max_attempts
                FROM scheduled_tasks
                WHERE (
                        (status = 'PENDING' AND scheduled_at <= UTC_TIMESTAMP(3))
                        OR (status = 'RUNNING' AND lease_expires_at < UTC_TIMESTAMP(3))
                      )
                  AND attempt_count < max_attempts
                ORDER BY scheduled_at ASC, id ASC
                LIMIT 1
                FOR UPDATE SKIP LOCKED
                """, this::map);
        if (tasks.isEmpty()) {
            return Optional.empty();
        }
        ClaimedTask task = tasks.get(0);
        // The worker identity is retained in the token, but every claim gets a
        // fresh token. Even the same worker cannot use an older claim's token
        // after its lease has expired and the task was reclaimed.
        String leaseToken = workerId + ":" + UUID.randomUUID();
        int updated = jdbcTemplate.update("""
                UPDATE scheduled_tasks
                SET status = 'RUNNING',
                    started_at = UTC_TIMESTAMP(3),
                    attempt_count = attempt_count + 1,
                    lease_owner = ?,
                    lease_expires_at = DATE_ADD(UTC_TIMESTAMP(3), INTERVAL ? SECOND),
                    last_error = NULL
                WHERE id = ? AND attempt_count < max_attempts
                """, leaseToken, leaseSeconds, task.id());
        if (updated != 1) {
            return Optional.empty();
        }
        return Optional.of(new ClaimedTask(
                task.id(), task.taskType(), task.businessType(), task.businessId(),
                task.attemptCount() + 1, task.maxAttempts(), leaseToken));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSuccess(Long taskId, String leaseToken) {
        return jdbcTemplate.update("""
                UPDATE scheduled_tasks
                SET status = 'SUCCEEDED',
                    finished_at = UTC_TIMESTAMP(3),
                    lease_owner = NULL,
                    lease_expires_at = NULL,
                    last_error = NULL
                WHERE id = ? AND status = 'RUNNING' AND lease_owner = ?
                """, taskId, leaseToken) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markFailure(Long taskId, String leaseToken, String error) {
        String safeError = error == null ? "task failed" : error;
        if (safeError.length() > 1000) {
            safeError = safeError.substring(0, 1000);
        }
        return jdbcTemplate.update("""
                UPDATE scheduled_tasks
                SET status = CASE WHEN attempt_count >= max_attempts THEN 'DEAD' ELSE 'PENDING' END,
                    scheduled_at = CASE WHEN attempt_count >= max_attempts
                                        THEN scheduled_at
                                        ELSE DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 30 SECOND) END,
                    finished_at = CASE WHEN attempt_count >= max_attempts
                                       THEN UTC_TIMESTAMP(3) ELSE NULL END,
                    lease_owner = NULL,
                    lease_expires_at = NULL,
                    last_error = ?
                WHERE id = ? AND status = 'RUNNING' AND lease_owner = ?
                """, safeError, taskId, leaseToken) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int recoverExhaustedLeases() {
        return jdbcTemplate.update("""
                UPDATE scheduled_tasks
                SET status = 'DEAD',
                    finished_at = UTC_TIMESTAMP(3),
                    lease_owner = NULL,
                    lease_expires_at = NULL,
                    last_error = COALESCE(last_error, 'lease expired after maximum attempts')
                WHERE status = 'RUNNING'
                  AND lease_expires_at < UTC_TIMESTAMP(3)
                  AND attempt_count >= max_attempts
                """);
    }

    /** Joins the business transaction. Never call REQUIRES_NEW methods while holding its locks. */
    public Optional<TaskRow> lockById(Long taskId) {
        jdbcTemplate.queryForList("SELECT id FROM scheduled_tasks WHERE id=? FOR UPDATE", taskId);
        return findById(taskId);
    }

    public boolean ownsLease(TaskRow row, ClaimedTask claim) {
        Boolean valid = jdbcTemplate.queryForObject("""
                SELECT status='RUNNING' AND lease_owner=? AND lease_expires_at>UTC_TIMESTAMP(3)
                FROM scheduled_tasks WHERE id=?
                """, Boolean.class, claim.leaseToken(), row.id());
        return Boolean.TRUE.equals(valid);
    }

    public void finishInTransaction(Long taskId, String status, String error, boolean retry) {
        jdbcTemplate.update("""
                UPDATE scheduled_tasks SET status=?, last_error=?,
                scheduled_at=CASE WHEN ? THEN DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 30 SECOND) ELSE scheduled_at END,
                finished_at=CASE WHEN ? THEN NULL ELSE UTC_TIMESTAMP(3) END,
                lease_owner=NULL, lease_expires_at=NULL WHERE id=?
                """, status, error, retry, retry, taskId);
    }

    public List<Long> notificationTaskIds(Long notificationId) {
        return jdbcTemplate.queryForList("""
                SELECT id FROM scheduled_tasks WHERE task_type='SEND_NOTIFICATION'
                AND business_type='NOTIFICATION' AND business_id=? ORDER BY id
                """, Long.class, notificationId);
    }

    public List<Long> cancellationTaskIds(Long requestId) {
        return jdbcTemplate.queryForList("SELECT id FROM scheduled_tasks WHERE business_type='CANCELLATION_REQUEST' AND business_id=? ORDER BY id", Long.class, requestId);
    }

    public List<Long> deadNotificationIds() {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT t.business_id FROM scheduled_tasks t JOIN notifications n ON n.id=t.business_id
                WHERE t.task_type='SEND_NOTIFICATION' AND t.business_type='NOTIFICATION' AND t.status='DEAD'
                AND n.delivery_status='PENDING' AND COALESCE(t.last_error,'')<>'INVARIANT_FAILURE'
                ORDER BY t.business_id LIMIT 100
                """, Long.class);
    }

    public Optional<TaskRow> findById(Long taskId) {
        List<TaskRow> rows = jdbcTemplate.query("""
                SELECT id, task_type, business_type, business_id, status,
                       scheduled_at, started_at, finished_at, attempt_count,
                       max_attempts, lease_owner, lease_expires_at, last_error,
                       idempotency_key
                FROM scheduled_tasks WHERE id = ?
                """, (rs, rowNum) -> new TaskRow(
                rs.getLong("id"),
                rs.getString("task_type"),
                rs.getString("business_type"),
                rs.getLong("business_id"),
                rs.getString("status"),
                rs.getObject("scheduled_at", LocalDateTime.class),
                rs.getObject("started_at", LocalDateTime.class),
                rs.getObject("finished_at", LocalDateTime.class),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts"),
                rs.getString("lease_owner"),
                rs.getObject("lease_expires_at", LocalDateTime.class),
                rs.getString("last_error"),
                rs.getString("idempotency_key")), taskId);
        return rows.stream().findFirst();
    }

    private ClaimedTask map(ResultSet rs, int rowNum) throws SQLException {
        return new ClaimedTask(
                rs.getLong("id"),
                rs.getString("task_type"),
                rs.getString("business_type"),
                rs.getLong("business_id"),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts"),
                null);
    }

    public record ClaimedTask(
            Long id,
            String taskType,
            String businessType,
            Long businessId,
            int attemptCount,
            int maxAttempts,
            String leaseToken
    ) {
    }

    public record TaskRow(
            Long id,
            String taskType,
            String businessType,
            Long businessId,
            String status,
            LocalDateTime scheduledAt,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            int attemptCount,
            int maxAttempts,
            String leaseOwner,
            LocalDateTime leaseExpiresAt,
            String lastError,
            String idempotencyKey
    ) {
    }
}
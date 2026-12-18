package com.neighbortrade.module.notification.service;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.NotificationRepository.NotificationRow;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.TaskRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Objects;

/** IN_APP has no external side effect: a stale claim rolls back ALL prepared database writes. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class NotificationDeliverySupport {
    private final NotificationRepository notifications;
    private final ScheduledTaskRepository tasks;
    private final SnowflakeIdGenerator ids;
    private final JdbcTemplate jdbc;

    public NotificationDeliverySupport(NotificationRepository notifications, ScheduledTaskRepository tasks,
                                       SnowflakeIdGenerator ids, JdbcTemplate jdbc) {
        this.notifications=notifications; this.tasks=tasks; this.ids=ids; this.jdbc=jdbc;
    }

    public NotificationRow lock(Long id) {
        return notifications.lockById(id).orElseThrow(() -> new InvariantFailure("Notification not found"));
    }

    public NotificationRow deliver(NotificationRow row) {
        if ("SENT".equals(row.deliveryStatus())) return row;
        if ("FAILED".equals(row.deliveryStatus())) return row;
        if (!"PENDING".equals(row.deliveryStatus())) throw new InvariantFailure("Unknown notification status");
        if (!notifications.markSent(row.id())) throw new InvariantFailure("Notification transition failed");
        notifications.changed(row.recipientId());
        notifications.insertAttempt(ids.nextId(), row.id(), notifications.nextAttemptNo(row.id()), "SUCCESS", null, null);
        return notifications.findById(row.id()).orElseThrow();
    }

    /** Must be the final operation that acquires existing-row locks in a delivery transaction. */
    public void complete(ClaimedTask claim, NotificationRow row) {
        if (claim == null) return; // trusted stage-1 internal send; cancellation delivery disallows this entry point
        TaskRow task = validateAndLock(claim, row.id());
        tasks.finishInTransaction(task.id(), "FAILED".equals(row.deliveryStatus()) ? "CANCELLED" : "SUCCEEDED", null, false);
    }

    public TaskRow validateAndLock(ClaimedTask claim, Long notificationId) {
        TaskRow task=tasks.lockById(claim.id()).orElseThrow(() -> new InvariantFailure("Task not found"));
        if (!Objects.equals(task.taskType(), "SEND_NOTIFICATION") || !Objects.equals(task.businessType(), "NOTIFICATION")
                || !Objects.equals(task.businessId(), notificationId)
                || !Objects.equals(task.idempotencyKey(), "send-notification:"+notificationId)
                || !Objects.equals(claim.businessId(), notificationId)
                || !Objects.equals(claim.taskType(), task.taskType()) || !Objects.equals(claim.businessType(), task.businessType())) {
            throw new InvariantFailure("Task notification association mismatch");
        }
        if (!tasks.ownsLease(task,claim)) throw new StaleLease();
        return task;
    }

    /** Caller holds the notification row and (for cancellation notices) the request row. */
    public void suppress(NotificationRow row, String reason) {
        if (!notifications.markFailed(row.id())) return; // never rewrite SENT/FAILED history
        notifications.insertAttempt(ids.nextId(), row.id(), notifications.nextAttemptNo(row.id()),
                "FAILED", reason, "Notification no longer applicable to the business state");
        audit(row.id(), "NOTIFICATION_SUPPRESSED", reason);
    }

    /** All applicable notification rows must be locked before invoking this method. */
    public void cancelTasks(Long notificationId) {
        for (Long taskId : tasks.notificationTaskIds(notificationId)) {
            TaskRow task=tasks.lockById(taskId).orElseThrow();
            if ("PENDING".equals(task.status()) || "RUNNING".equals(task.status())) {
                tasks.finishInTransaction(task.id(), "CANCELLED", "BUSINESS_NOTIFICATION_SUPPRESSED", false);
            }
        }
    }

    /** Caller owns the business entity and notification. All tasks lock in id order before fencing. */
    public void suppressClaim(ClaimedTask claim,NotificationRow row,String reason) {
        for(Long id:tasks.notificationTaskIds(row.id()))tasks.lockById(id).orElseThrow();
        validateAndLock(claim,row.id());
        suppress(row,reason);
        cancelTasks(row.id());
    }

    public void audit(Long notificationId, String action, String summary) {
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary)
                VALUES (?,'SYSTEM',NULL,?,'NOTIFICATION',?,?)
                """, ids.nextId(), action, notificationId, summary);
    }

    public static class StaleLease extends RuntimeException { }
    public static class InvariantFailure extends RuntimeException {
        public InvariantFailure(String message) { super(message); }
    }
}

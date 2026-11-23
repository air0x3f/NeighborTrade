package com.neighbortrade.module.notification.service;

import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Only database/invariant failures exist for IN_APP. Never manufacture a channel-delivery attempt. */
@Service
public class ScheduledTaskFailureService {
    private static final Logger log=LoggerFactory.getLogger(ScheduledTaskFailureService.class);
    private final NotificationRepository notifications;
    private final ScheduledTaskRepository tasks;
    private final NotificationDeliverySupport delivery;
    public ScheduledTaskFailureService(NotificationRepository notifications, ScheduledTaskRepository tasks, NotificationDeliverySupport delivery) {
        this.notifications=notifications; this.tasks=tasks; this.delivery=delivery;
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void fail(ClaimedTask claim, RuntimeException failure) {
        if (failure instanceof NotificationDeliverySupport.StaleLease) return;
        // Read association without locks, then notifications -> scheduled_tasks. Never reverse this order.
        var head=tasks.findById(claim.id()).orElse(null);
        if (head==null) return;
        var notice="SEND_NOTIFICATION".equals(head.taskType()) && "NOTIFICATION".equals(head.businessType())
                ? notifications.lockById(head.businessId()).orElse(null) : null;
        var task=tasks.lockById(claim.id()).orElse(null);
        if (task==null || !tasks.ownsLease(task,claim)) return;
        boolean association=java.util.Objects.equals(task.businessId(),claim.businessId())
                && java.util.Objects.equals(task.taskType(),claim.taskType())
                && java.util.Objects.equals(task.businessType(),claim.businessType());
        if ("SEND_NOTIFICATION".equals(task.taskType()) && notice!=null) {
            association=association && "NOTIFICATION".equals(task.businessType())
                    && java.util.Objects.equals(task.idempotencyKey(),"send-notification:"+task.businessId())
                    && notice!=null && java.util.Objects.equals(notice.id(),task.businessId());
        }
        if (!association || failure instanceof NotificationDeliverySupport.InvariantFailure) {
            tasks.finishInTransaction(task.id(),"DEAD","INVARIANT_FAILURE",false);
            log.error("Task {} terminated after an association or business invariant failure",task.id());
            return; // Never change an unrelated notification or invent an attempt.
        }
        if (notice!=null && "SENT".equals(notice.deliveryStatus())) {
            tasks.finishInTransaction(task.id(),"SUCCEEDED",null,false);
            return;
        }
        if (notice!=null && "FAILED".equals(notice.deliveryStatus())) {
            tasks.finishInTransaction(task.id(),"CANCELLED","NOTIFICATION_ALREADY_TERMINAL",false);
            return;
        }
        boolean exhausted=task.attemptCount()>=task.maxAttempts();
        tasks.finishInTransaction(task.id(),exhausted?"DEAD":"PENDING", notice==null && "SEND_NOTIFICATION".equals(task.taskType()) ? "Notification not found" : "IN_APP_PROCESSING_FAILURE:"+failure.getClass().getSimpleName(),!exhausted);
        if (exhausted && notice!=null && notifications.markFailed(notice.id())) {
            delivery.audit(notice.id(),"NOTIFICATION_PROCESSING_EXHAUSTED","IN_APP infrastructure retries exhausted; no channel-delivery failure attempt recorded");
        }
    }

    /** One notification per transaction. A failed repair never partially commits task/notice/audit changes. */
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void reconcile(Long notificationId) {
        var notice=notifications.lockById(notificationId).orElse(null);
        if (notice==null || !"PENDING".equals(notice.deliveryStatus())) return;
        boolean dead=false;
        for (Long id : tasks.notificationTaskIds(notificationId)) {
            var task=tasks.lockById(id).orElseThrow();
            if (!java.util.Objects.equals(task.idempotencyKey(),"send-notification:"+notificationId)) {
                log.error("Noncanonical duplicate notification task {} requires manual inspection",id);
                return;
            }
            if ("PENDING".equals(task.status()) || "RUNNING".equals(task.status())) return;
            // A mismatched/missing business association must not mutate notifications via reconciliation.
            if ("INVARIANT_FAILURE".equals(task.lastError())) return;
            dead |= "DEAD".equals(task.status());
        }
        if (dead && notifications.markFailed(notificationId)) {
            delivery.audit(notificationId,"NOTIFICATION_RECONCILED_FAILED","Dead IN_APP processing task; delivery outcome unavailable; no attempt manufactured");
        }
    }
}

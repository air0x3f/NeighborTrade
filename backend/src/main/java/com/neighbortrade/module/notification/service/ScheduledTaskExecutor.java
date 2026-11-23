package com.neighbortrade.module.notification.service;

import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Persistent task poller. Claiming a task commits the lease before the business
 * handler starts, so the scheduled_tasks row lock is never held while locking
 * products/reservations.
 */
@Component
public class ScheduledTaskExecutor {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskExecutor.class);
    private static final int LEASE_SECONDS = 60;
    private static final int MAX_TASKS_PER_POLL = 25;

    private final ScheduledTaskRepository taskRepository;
    private final NotificationService notificationService;
    private final java.util.List<BusinessTaskHandler> businessHandlers;
    private final ScheduledTaskFailureService failureService;
    private final String workerId = "worker-" + UUID.randomUUID();

    @Value("${neighbortrade.tasks.enabled:true}")
    private boolean pollingEnabled;

    public ScheduledTaskExecutor(ScheduledTaskRepository taskRepository,
                                 NotificationService notificationService,
                                 java.util.List<BusinessTaskHandler> businessHandlers, ScheduledTaskFailureService failureService) {
        this.taskRepository = taskRepository;
        this.notificationService = notificationService;
        this.businessHandlers = java.util.List.copyOf(businessHandlers);
        this.failureService = failureService;
    }

    @Scheduled(fixedDelayString = "${neighbortrade.tasks.poll-interval-ms:1000}")
    public void poll() {
        if (!pollingEnabled) {
            return;
        }
        try {
            taskRepository.recoverExhaustedLeases();
            for (Long notificationId : taskRepository.deadNotificationIds()) failureService.reconcile(notificationId);
        } catch (RuntimeException ex) {
            log.error("Could not recover exhausted scheduled task leases", ex);
        }
        for (int i = 0; i < MAX_TASKS_PER_POLL; i++) {
            if (!runOne()) {
                return;
            }
        }
    }

    public boolean runOne() {
        ScheduledTaskRepository.ClaimedTask task = taskRepository
                .claimDue(workerId, LEASE_SECONDS)
                .orElse(null);
        if (task == null) {
            return false;
        }
        try {
            if (NotificationOutboxService.SEND_TASK.equals(task.taskType())) {
                notificationService.send(task);
            } else {
                var matches=businessHandlers.stream().filter(handler -> handler.supports(task.taskType())).toList();
                if (matches.size()!=1) throw new IllegalStateException("Task must have exactly one business handler: " + task.taskType());
                matches.get(0).execute(task);
            }
            taskRepository.markSuccess(task.id(), task.leaseToken());
        } catch (RuntimeException ex) {
            log.error("Scheduled task {} failed", task.id(), ex);
            try {
                failureService.fail(task, ex);
            } catch (RuntimeException markFailure) {
                log.error("Could not mark scheduled task {} failed", task.id(), markFailure);
            }
        }
        return true;
    }
}

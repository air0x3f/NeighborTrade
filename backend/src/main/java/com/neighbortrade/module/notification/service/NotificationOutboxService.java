package com.neighbortrade.module.notification.service;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Writes notification outbox rows and their delivery tasks inside the caller's
 * business transaction. No external channel is called here.
 */
@Service
public class NotificationOutboxService {

    public record Published(String business,Long id,String type,String key) {}
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher events;

    public static final String SEND_TASK = "SEND_NOTIFICATION";

    private final NotificationRepository notificationRepository;
    private final ScheduledTaskRepository taskRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public NotificationOutboxService(NotificationRepository notificationRepository,
                                     ScheduledTaskRepository taskRepository,
                                     SnowflakeIdGenerator idGenerator) {
        this(notificationRepository, taskRepository, idGenerator, Clock.systemUTC());
    }

    NotificationOutboxService(NotificationRepository notificationRepository,
                              ScheduledTaskRepository taskRepository,
                              SnowflakeIdGenerator idGenerator,
                              Clock clock) {
        this.notificationRepository = notificationRepository;
        this.taskRepository = taskRepository;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long publish(Long recipientId,
                        Long reservationId,
                        String notificationType,
                        String title,
                        String content,
                        String dedupeKey) {
        return publishBusiness("RESERVATION", reservationId, recipientId, notificationType, title, content, dedupeKey);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long publishBusiness(String businessType, Long businessId, Long recipientId,
                                String notificationType, String title, String content, String dedupeKey) {
        long notificationId = notificationRepository.insertPending(
                idGenerator.nextId(),
                recipientId,
                businessType,
                businessId,
                notificationType,
                title,
                content,
                dedupeKey);
        taskRepository.insert(
                idGenerator.nextId(),
                SEND_TASK,
                "NOTIFICATION",
                notificationId,
                utcNow(),
                "send-notification:" + notificationId);
        if(events!=null)events.publishEvent(new Published(businessType,businessId,notificationType,dedupeKey));
        return notificationId;
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
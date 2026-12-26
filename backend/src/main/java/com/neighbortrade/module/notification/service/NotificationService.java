package com.neighbortrade.module.notification.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.dto.NotificationResponse;
import com.neighbortrade.module.notification.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

@Service
public class NotificationService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<com.neighbortrade.common.contract.SwapNoticePolicy> matchPolicy;


    private final NotificationRepository notificationRepository;
    private final NotificationDeliverySupport delivery;
    private final java.util.Map<String,BusinessNotificationDelivery> businessDelivery;
    private final TransactionTemplate deliveryTransaction;

    public NotificationService(NotificationRepository notificationRepository,
                               NotificationDeliverySupport delivery, List<BusinessNotificationDelivery> handlers,
                               PlatformTransactionManager manager) {
        this.notificationRepository = notificationRepository;
        this.delivery = delivery;
        this.businessDelivery = handlers.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                BusinessNotificationDelivery::businessType, java.util.function.Function.identity()));
        if (!businessDelivery.containsKey("CANCELLATION_REQUEST")) throw new IllegalStateException("Missing cancellation delivery policy");
        this.deliveryTransaction = new TransactionTemplate(manager);
        deliveryTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        deliveryTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * The in-app notification is considered delivered when this transaction
     * commits. sent_at is therefore the delivery time, not the user's read time.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PageResponse<NotificationResponse> myNotifications(Long recipientId,
                                                              String status,
                                                              int page,
                                                              int size) {
        return myNotifications(recipientId,status,page,size,null);
    }
    public PageResponse<NotificationResponse> myNotifications(Long recipientId,String status,int page,int size,String group) {
        String normalizedStatus = status == null ? null : status.trim().toUpperCase(Locale.ROOT);
        if (normalizedStatus != null && (normalizedStatus.isBlank()
                || (!normalizedStatus.equals("PENDING") && !normalizedStatus.equals("SENT") && !normalizedStatus.equals("FAILED")))) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "status must be PENDING, SENT or FAILED");
        }
        PageResponse<NotificationRepository.NotificationRow> result =
                notificationRepository.findMyPage(recipientId, normalizedStatus, page, size,group);
        List<NotificationResponse> content = result.content().stream()
                .map(row -> new NotificationResponse(
                        row.id(),
                        row.notificationType(),
                        row.title(),
                        row.content(),
                        row.businessType(),
                        row.businessId(),
                        row.deliveryStatus(),
                        toInstant(row.sentAt()),
                        toInstant(row.readAt()),
                        toInstant(row.createdAt())))
                .toList();
        return PageResponse.of(content, result.page(), result.size(), result.totalElements());
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long recipient) { return notificationRepository.unreadCount(recipient); }

    @Transactional
    public void markRead(Long recipient, Long notificationId) {
        var row = notificationRepository.findById(notificationId)
                .filter(value -> java.util.Objects.equals(value.recipientId(), recipient))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!"SENT".equals(row.deliveryStatus())) throw new ApiException(ErrorCode.CONFLICT, "Only delivered notifications can be marked read");
        notificationRepository.markRead(notificationId, recipient);
        notificationRepository.changed(recipient);
    }

    /** Called only by the persistent worker; all effects roll back if its claim is stale. */
    public void send(ClaimedTask claim) {
        var head=notificationRepository.findById(claim.businessId()).orElseThrow(
                () -> new IllegalStateException("Notification not found"));
        if (businessDelivery.containsKey(head.businessType())) {
            businessDelivery.get(head.businessType()).deliver(claim);
            return;
        }
        deliveryTransaction.executeWithoutResult(status -> {
            var row=delivery.lock(head.id());
            if (!java.util.Objects.equals(head.businessType(),row.businessType())
                    || !java.util.Objects.equals(head.businessId(),row.businessId())) {
                throw new NotificationDeliverySupport.InvariantFailure("Notification association changed");
            }
            if(("NEW_FOLLOWER".equals(row.notificationType()) || "FOLLOWED_PRODUCT".equals(row.notificationType()))
                    && "PENDING".equals(row.deliveryStatus()) && !notificationRepository.allowsSocial(row.recipientId(),row.notificationType())){
                delivery.suppressClaim(claim,row,"SUPPRESSED_SOCIAL_PREFERENCE");
                return;
            }
            if("SWAP_MATCH".equals(row.notificationType()) && "PENDING".equals(row.deliveryStatus())
                    && !matchPolicy.getObject().valid(row.recipientId(),row.dedupeKey())){
                delivery.suppressClaim(claim,row,"SUPPRESSED_STALE_MATCH");
                return;
            }
            var sent=delivery.deliver(row);
            delivery.complete(claim,sent);
        });
    }

    /** Compatibility for trusted stage-1 internal callers. Cancellation notices require a claim. */
    public void send(Long notificationId) {
        deliveryTransaction.executeWithoutResult(status -> {
            var row=delivery.lock(notificationId);
            if ("SWAP_MATCH".equals(row.notificationType()) || businessDelivery.containsKey(row.businessType())) {
                throw new NotificationDeliverySupport.InvariantFailure("Cancellation delivery requires a task claim");
            }
            delivery.deliver(row);
        });
    }
}

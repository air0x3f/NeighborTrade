package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.NotificationRepository.NotificationRow;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.NotificationDeliverySupport;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.reservation.repository.CancellationRepository;
import com.neighbortrade.module.reservation.repository.CancellationRepository.Request;
import com.neighbortrade.module.reservation.repository.CancellationRepository.Deadline;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository.ReservationRow;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneOffset;
import com.neighbortrade.module.reservation.dto.CancellationResponse;
import java.util.*;
import java.util.function.Supplier;

/** Cancellation stage 2. Every writer locks product -> reservation -> request -> deadline -> notification -> task. */
@Service
public class CancellationService {
    private final com.neighbortrade.common.contract.ReservationGroupPort groups;
    public static final String BUSINESS="CANCELLATION_REQUEST";
    private final CancellationRepository cancellations;
    private final ReservationWriteRepository reservations;
    private final ProductWriteRepository products;
    private final NotificationRepository notifications;
    private final NotificationOutboxService outbox;
    private final ScheduledTaskRepository tasks;
    private final NotificationDeliverySupport delivery;
    private final SnowflakeIdGenerator ids;
    private final TransactionTemplate tx;
    private final WaitlistService waitlist;
    private final com.neighbortrade.common.contract.PlatformReviewCasePort platformCases;

    public CancellationService(CancellationRepository cancellations, ReservationWriteRepository reservations,
            ProductWriteRepository products, NotificationRepository notifications, NotificationOutboxService outbox,
            ScheduledTaskRepository tasks, NotificationDeliverySupport delivery, SnowflakeIdGenerator ids,
            PlatformTransactionManager manager, com.neighbortrade.common.contract.PlatformReviewCasePort platformCases, com.neighbortrade.common.contract.ReservationGroupPort groups, WaitlistService waitlist) {
        this.groups=groups;
        this.platformCases=platformCases;
        this.waitlist=waitlist;
        this.cancellations=cancellations; this.reservations=reservations; this.products=products;
        this.notifications=notifications; this.outbox=outbox; this.tasks=tasks; this.delivery=delivery;
        this.ids=ids; this.tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public CancellationResponse create(AuthenticatedUser actor, Long reservationId, String reason) {
        String normalized=reason(reason);
        Long id=transaction(() -> {
            ReservationRow reservation=lockReservation(reservationId);
            participant(actor, reservation);
            if (!"ACCEPTED".equals(reservation.status())) throw new ApiException(ErrorCode.CANCELLATION_STATE_CONFLICT);
            long requestId=ids.nextId();
            cancellations.create(requestId,reservationId,actor.id(),normalized);
            cancellations.transitionReservation(reservationId,"ACCEPTED","CANCEL_PENDING",null);
            groups.transitionPartner(reservationId,"ACCEPTED","CANCEL_PENDING",null);
            Request request=cancellations.lock(requestId);
            publish(request,other(reservation,actor.id()),"CANCELLATION_REQUESTED","对方申请取消预约，请处理。");
            audit(actor.id(), requestId, "CANCELLATION_REQUESTED", "status=CANCEL_PENDING");
            return requestId;
        });
        return detail(actor,id);
    }

    public List<CancellationResponse> list(AuthenticatedUser actor, Long reservationId) {
        return transaction(() -> {
            ReservationRow row=reservations.findById(reservationId).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
            participantOrAdmin(actor,row);
            return cancellations.ids(reservationId).stream().map(id -> response(cancellations.find(id).orElseThrow())).toList();
        });
    }

    public CancellationResponse detail(AuthenticatedUser actor, Long requestId) {
        return transaction(() -> {
            Request request=find(requestId);
            ReservationRow row=reservations.findById(request.reservationId()).orElseThrow();
            participantOrAdmin(actor,row);
            return response(request);
        });
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public CancellationResponse resolve(AuthenticatedUser actor, Long requestId, String action, String note) {
        if (!Set.of("APPROVED","REJECTED","WITHDRAWN").contains(action)) throw new IllegalArgumentException("Invalid cancellation action");
        if (note != null && note.length()>1000) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        boolean expired=transaction(() -> {
            Locked locked=lock(requestId);
            Request request=locked.request();
            participant(actor,locked.reservation());
            boolean requester=Objects.equals(actor.id(),request.requestedBy());
            if (("WITHDRAWN".equals(action) && !requester) || (!"WITHDRAWN".equals(action) && requester)) {
                throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN);
            }
            if (request.escalatedAt()!=null || "PLATFORM_REVIEW".equals(locked.reservation().status())) return true;
            if (!"PENDING".equals(request.status()) || !"CANCEL_PENDING".equals(locked.reservation().status())) {
                throw new ApiException(ErrorCode.CANCELLATION_STATE_CONFLICT);
            }
            if (due(locked)) {
                escalate(locked);
                return true; // commit escalation, then return conflict outside the transaction
            }
            cancellations.resolve(request,actor.id(),action,note);
            cancellations.transitionReservation(request.reservationId(),"CANCEL_PENDING", "APPROVED".equals(action)?"CANCELLED":"ACCEPTED",request.requestReason());
            groups.transitionPartner(request.reservationId(),"CANCEL_PENDING","APPROVED".equals(action)?"CANCELLED":"ACCEPTED",request.requestReason());
            if ("APPROVED".equals(action)) waitlist.advanceLocked(locked.reservation().productId());
            if (locked.deadline()!=null) cancellations.finishDeadline(requestId,"APPROVED".equals(action)?"COMPLETED":"CANCELLED");
            String outcomeMessage=switch(action) {
                case "APPROVED" -> "取消申请已获同意，预约已取消。";
                case "REJECTED" -> "取消申请已被拒绝，预约继续有效。";
                default -> "对方已撤回取消申请，预约继续有效。";
            };
            publish(request,other(locked.reservation(),actor.id()),"CANCELLATION_"+action,outcomeMessage);
            audit(actor.id(),requestId,"CANCELLATION_"+action,"result="+action);
            suppressPendingNotices(requestId);
            return false;
        });
        if (expired) throw new ApiException(ErrorCode.CANCELLATION_DEADLINE_PASSED);
        return detail(actor,requestId);
    }

    /** Routing reads are untrusted; lock and validate every association again before committing. */
    public void send(ClaimedTask claim) {
        transaction(() -> {
            NotificationRow head=notifications.findById(claim.businessId()).orElseThrow(() -> new NotificationDeliverySupport.InvariantFailure("Notification not found"));
            if (!BUSINESS.equals(head.businessType()) || head.businessId()==null) throw new NotificationDeliverySupport.InvariantFailure("Cancellation notification association mismatch");
            if (cancellations.find(head.businessId()).isEmpty()) throw new NotificationDeliverySupport.InvariantFailure("Cancellation request not found");
            Locked locked=lock(head.businessId());
            NotificationRow row=delivery.lock(head.id());
            if (!BUSINESS.equals(row.businessType()) || !Objects.equals(row.businessId(),locked.request().id())
                    || !Objects.equals(head.notificationType(),row.notificationType())) {
                throw new NotificationDeliverySupport.InvariantFailure("Notification association changed");
            }
            checkRecipientAndType(locked,row);
            if ("FAILED".equals(row.deliveryStatus())) {
                if (notifications.nextAttemptNo(row.id())==1) throw new NotificationDeliverySupport.InvariantFailure("Failed cancellation notification has no delivery history");
                delivery.complete(claim,row);
                return null;
            }
            if ("SENT".equals(row.deliveryStatus())) {
                checkActivation(locked,row);
                delivery.complete(claim,row);
                return null;
            }
            if (!allowed(locked,row)) {
                delivery.suppress(row,"SUPPRESSED_CANCELLATION_STATE");
                // Validate after all notification writes; failure rolls them back. No external channel exists.
                delivery.validateAndLock(claim,row.id());
                delivery.cancelTasks(row.id());
                return null;
            }
            NotificationRow sent=delivery.deliver(row);
            if ("CANCELLATION_REQUESTED".equals(row.notificationType())) activate(locked,sent);
            if ("CANCELLATION_REMINDER_24H".equals(row.notificationType())) cancellations.reminded(row.businessId(),24,sent.sentAt());
            if ("CANCELLATION_REMINDER_40H".equals(row.notificationType())) cancellations.reminded(row.businessId(),40,sent.sentAt());
            delivery.complete(claim,sent); // lock/check task LAST; stale claims roll back delivery and deadline activation
            return null;
        });
    }

    public void runTask(ClaimedTask claim) {
        transaction(() -> {
            if (!Set.of("CANCELLATION_REMINDER_24H","CANCELLATION_REMINDER_40H","CANCELLATION_ESCALATE_48H").contains(claim.taskType())) {
                throw new NotificationDeliverySupport.InvariantFailure("Unknown cancellation task type");
            }
            if (!BUSINESS.equals(claim.businessType())) throw new NotificationDeliverySupport.InvariantFailure("Invalid cancellation task business type");
            Locked locked=lock(claim.businessId());
            if ("PENDING".equals(locked.request().status()) && locked.request().escalatedAt()==null
                    && "CANCEL_PENDING".equals(locked.reservation().status()) && locked.deadline()!=null) {
                if (due(locked)) escalate(locked);
                else {
                    int hour=switch (claim.taskType()) {
                        case "CANCELLATION_REMINDER_24H" -> 24;
                        case "CANCELLATION_REMINDER_40H" -> 40;
                        case "CANCELLATION_ESCALATE_48H" -> 48;
                        default -> throw new NotificationDeliverySupport.InvariantFailure("Unknown cancellation task type");
                    };
                    if (hour<48 && !cancellations.now().isBefore(locked.deadline().startedAt().plusHours(hour))) {
                        publish(locked.request(),other(locked.reservation(),locked.request().requestedBy()),claim.taskType(),"取消申请仍待处理，请及时查看。");
                    } else if (hour==48 || cancellations.now().isBefore(locked.deadline().startedAt().plusHours(hour))) {
                        throw new IllegalStateException("Cancellation task ran before its deadline");
                    }
                }
            }
            var task=tasks.lockById(claim.id()).orElseThrow();
            if (!Objects.equals(task.businessType(),BUSINESS) || !Objects.equals(task.businessId(),claim.businessId())
                    || !Objects.equals(task.taskType(),claim.taskType()) || !Objects.equals(task.idempotencyKey(),taskKey(claim.taskType(),claim.businessId()))) {
                throw new NotificationDeliverySupport.InvariantFailure("Cancellation task association mismatch");
            }
            if (!tasks.ownsLease(task,claim)) throw new NotificationDeliverySupport.StaleLease();
            tasks.finishInTransaction(task.id(),"SUCCEEDED",null,false);
            return null;
        });
    }

    private void activate(Locked locked, NotificationRow sent) {
        Request request=locked.request();
        if (request.noticeNotificationId()!=null || locked.deadline()!=null) throw new NotificationDeliverySupport.InvariantFailure("Cancellation deadline already activated");
        cancellations.activate(ids.nextId(),request,sent.id(),sent.sentAt());
        for (int hour : new int[]{24,40,48}) {
            String type=hour==48?"CANCELLATION_ESCALATE_48H":"CANCELLATION_REMINDER_"+hour+"H";
            tasks.insert(ids.nextId(),type,BUSINESS,request.id(),sent.sentAt().plusHours(hour),taskKey(type,request.id()));
        }
    }

    private void checkActivation(Locked locked, NotificationRow row) {
        if (!"CANCELLATION_REQUESTED".equals(row.notificationType())) return;
        Deadline deadline=locked.deadline();
        if (deadline==null || !Objects.equals(locked.request().noticeNotificationId(),row.id())
                || !Objects.equals(deadline.notificationId(),row.id()) || !Objects.equals(deadline.startedAt(),row.sentAt())
                || !Objects.equals(deadline.deadlineAt(),row.sentAt().plusHours(48))) {
            throw new NotificationDeliverySupport.InvariantFailure("SENT cancellation notice deadline mismatch");
        }
    }

    private boolean allowed(Locked locked, NotificationRow row) {
        String type=row.notificationType();
        if (Set.of("CANCELLATION_APPROVED","CANCELLATION_REJECTED","CANCELLATION_WITHDRAWN","CANCELLATION_ESCALATED").contains(type)) return true;
        if (!"PENDING".equals(locked.request().status()) || locked.request().escalatedAt()!=null
                || !"CANCEL_PENDING".equals(locked.reservation().status())) return false;
        if ("CANCELLATION_REQUESTED".equals(type)) return locked.request().noticeNotificationId()==null && locked.deadline()==null;
        if (locked.deadline()==null || !"PENDING".equals(locked.deadline().status())) return false;
        int hour="CANCELLATION_REMINDER_24H".equals(type)?24:40;
        LocalDateTime now=cancellations.now();
        return !now.isBefore(locked.deadline().startedAt().plusHours(hour)) && now.isBefore(locked.deadline().deadlineAt());
    }

    private void checkRecipientAndType(Locked locked, NotificationRow row) {
        String type=row.notificationType();
        if (!Set.of("CANCELLATION_REQUESTED","CANCELLATION_REMINDER_24H","CANCELLATION_REMINDER_40H",
                "CANCELLATION_APPROVED","CANCELLATION_REJECTED","CANCELLATION_WITHDRAWN","CANCELLATION_ESCALATED").contains(type)) {
            throw new NotificationDeliverySupport.InvariantFailure("Unknown cancellation notification type");
        }
        Long recipient=row.recipientId();
        if (!Objects.equals(recipient,locked.reservation().buyerId()) && !Objects.equals(recipient,locked.reservation().sellerId())) {
            throw new NotificationDeliverySupport.InvariantFailure("Cancellation notification recipient is not a participant");
        }
        if ((type.equals("CANCELLATION_REQUESTED") || type.startsWith("CANCELLATION_REMINDER_"))
                && Objects.equals(recipient,locked.request().requestedBy())) throw new NotificationDeliverySupport.InvariantFailure("Cancellation notice addressed to requester");
    }

    private void escalate(Locked locked) {
        cancellations.escalate(locked.request().id());
        cancellations.transitionReservation(locked.request().reservationId(),"CANCEL_PENDING","PLATFORM_REVIEW",null);
        groups.transitionPartner(locked.request().reservationId(),"CANCEL_PENDING","PLATFORM_REVIEW",null);
        platformCases.openForCancellation(locked.request().id());
        for (Long recipient : List.of(locked.reservation().buyerId(),locked.reservation().sellerId())) {
            publish(locked.request(),recipient,"CANCELLATION_ESCALATED","取消申请已转入平台审查，商品继续保留预约占用。");
        }
        audit(null,locked.request().id(),"CANCELLATION_ESCALATED","reservationStatus=PLATFORM_REVIEW; requestStatus=PENDING");
    }

    private void suppressPendingNotices(Long requestId) {
        List<NotificationRow> rows=notifications.pendingCancellationNotices(requestId).stream().map(delivery::lock).toList();
        for (NotificationRow row : rows) {
            if ("PENDING".equals(row.deliveryStatus())) delivery.suppress(row,"SUPPRESSED_CANCELLATION_RESOLVED");
            else delivery.audit(row.id(), "SENT".equals(row.deliveryStatus())?"CANCELLATION_ENDED_AFTER_NOTICE_SENT":"CANCELLATION_ENDED_AFTER_NOTICE_FAILED", "Cancellation request resolved; delivery history unchanged");
        }
        // Lock all pre-existing notification tasks in primary-key order after ALL notice rows.
        List<Long> taskIds=java.util.stream.Stream.concat(
                rows.stream().flatMap(row -> tasks.notificationTaskIds(row.id()).stream()),
                tasks.cancellationTaskIds(requestId).stream()).distinct().sorted().toList();
        for (Long taskId : taskIds) {
            var task=tasks.lockById(taskId).orElseThrow();
            NotificationRow notice=rows.stream().filter(n -> Objects.equals(n.id(),task.businessId())).findFirst().orElse(null);
            boolean cancel=BUSINESS.equals(task.businessType()) || (notice!=null && !"SENT".equals(notice.deliveryStatus()));
            if (cancel && (task.status().equals("PENDING") || task.status().equals("RUNNING"))) {
                tasks.finishInTransaction(taskId,"CANCELLED","CANCELLATION_RESOLVED",false);
            }
        }
    }

    private Locked lock(Long requestId) {
        Request head=find(requestId);
        ReservationRow reservation=lockReservation(head.reservationId());
        Request request=cancellations.lock(requestId);
        if (!Objects.equals(request.reservationId(),reservation.id())) throw new NotificationDeliverySupport.InvariantFailure("Cancellation reservation association changed");
        Deadline deadline=cancellations.deadline(requestId,true).orElse(null);
        if (deadline!=null) {
            NotificationRow notice=notifications.findById(deadline.notificationId()).orElseThrow(
                    () -> new NotificationDeliverySupport.InvariantFailure("Deadline notice missing"));
            if (!Objects.equals(request.noticeNotificationId(),notice.id()) || !"SENT".equals(notice.deliveryStatus())
                    || !BUSINESS.equals(notice.businessType()) || !Objects.equals(notice.businessId(),request.id())
                    || !"CANCELLATION_REQUESTED".equals(notice.notificationType())
                    || !Objects.equals(deadline.startedAt(),notice.sentAt())
                    || !Objects.equals(deadline.deadlineAt(),notice.sentAt().plusHours(48))) {
                throw new NotificationDeliverySupport.InvariantFailure("Deadline delivery association mismatch");
            }
        } else if (request.noticeNotificationId()!=null) {
            throw new NotificationDeliverySupport.InvariantFailure("Cancellation notice linked without deadline");
        }
        return new Locked(reservation,request,deadline);
    }

    private ReservationRow lockReservation(Long id) {
        groups.lockGroup(id);
        ReservationRow head=reservations.findById(id).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        products.lockById(head.productId()).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        ReservationRow row=reservations.lockById(id).orElseThrow();
        if (!Objects.equals(head.productId(),row.productId())) throw new NotificationDeliverySupport.InvariantFailure("Reservation product association changed");
        return row;
    }

    private Request find(Long id) { return cancellations.find(id).orElseThrow(() -> new ApiException(ErrorCode.CANCELLATION_NOT_FOUND)); }
    private boolean due(Locked locked) { return locked.deadline()!=null && !cancellations.now().isBefore(locked.deadline().deadlineAt()); }
    private Long other(ReservationRow row, Long user) { return Objects.equals(row.buyerId(),user)?row.sellerId():row.buyerId(); }
    private void participant(AuthenticatedUser actor, ReservationRow row) {
        if (!Objects.equals(actor.id(),row.buyerId()) && !Objects.equals(actor.id(),row.sellerId())) throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN);
    }
    private void participantOrAdmin(AuthenticatedUser actor, ReservationRow row) { if (!actor.roles().contains("ADMIN")) participant(actor,row); }
    private String reason(String reason) {
        if (reason==null || reason.isBlank() || reason.trim().length()>1000) throw new ApiException(ErrorCode.VALIDATION_ERROR,"Cancellation reason must contain 1 to 1000 characters");
        return reason.trim();
    }
    private static String taskKey(String type, Long id) { return "cancellation:"+id+":"+type; }
    private void publish(Request request, Long recipient, String type, String content) {
        outbox.publishBusiness(BUSINESS,request.id(),recipient,type,"预约取消通知",content,"cancellation:"+request.id()+":"+type+":"+recipient);
    }
    private void audit(Long actor, Long requestId, String action, String summary) {
        cancellations.audit(ids.nextId(),actor,requestId,action,summary);
    }
    private CancellationResponse response(Request request) {
        Deadline deadline=cancellations.deadline(request.id(),false).orElse(null);
        return new CancellationResponse(request.id(),request.reservationId(),request.requestedBy(),request.status(),request.requestReason(),
                request.noticeNotificationId(),deadline==null?null:instant(deadline.startedAt()),deadline==null?null:instant(deadline.deadlineAt()),
                instant(request.reminded24hAt()),instant(request.reminded40hAt()),instant(request.escalatedAt()),request.respondedBy(),
                instant(request.respondedAt()),instant(request.withdrawnAt()),request.resolutionNote(),instant(request.createdAt()));
    }
    private <T> T transaction(Supplier<T> action) { return ReservationTransactionRetry.execute(() -> tx.execute(status -> action.get())); }
    private record Locked(ReservationRow reservation, Request request, Deadline deadline) { }
    private static Instant instant(LocalDateTime value) { return value==null?null:value.toInstant(ZoneOffset.UTC); }
}

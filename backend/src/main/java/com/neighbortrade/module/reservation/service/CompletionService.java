package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository.LockedProduct;
import com.neighbortrade.module.reservation.dto.CompletionResponse;
import com.neighbortrade.module.reservation.repository.CompletionRepository;
import com.neighbortrade.module.reservation.repository.CompletionRepository.Receipt;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository.ReservationRow;
import com.neighbortrade.module.reservation.repository.TradeArrangementRepository;
import com.neighbortrade.module.reservation.repository.TradeArrangementRepository.Row;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

@Service
public class CompletionService {
    private final com.neighbortrade.common.contract.ReservationGroupPort groups;
    private final ReservationWriteRepository reservations;
    private final ProductWriteRepository products;
    private final TradeArrangementRepository arrangements;
    private final CompletionRepository receipts;
    private final SnowflakeIdGenerator ids;
    private final NotificationOutboxService outbox;
    private final TransactionTemplate write;
    private final TransactionTemplate read;
    private final com.neighbortrade.common.contract.ReviewPeriodPort period;
    private final WaitlistService waitlist;

    public CompletionService(ReservationWriteRepository reservations, ProductWriteRepository products,
            TradeArrangementRepository arrangements, CompletionRepository receipts, SnowflakeIdGenerator ids,
            NotificationOutboxService outbox, PlatformTransactionManager manager, com.neighbortrade.common.contract.ReservationGroupPort groups, WaitlistService waitlist, com.neighbortrade.common.contract.ReviewPeriodPort period) {
        this.period=period;
        this.groups=groups;
        this.reservations = reservations; this.products = products; this.arrangements = arrangements;
        this.receipts = receipts; this.ids = ids; this.outbox = outbox;
        this.waitlist = waitlist;
        write = new TransactionTemplate(manager);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read = new TransactionTemplate(manager);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    public CompletionResponse status(AuthenticatedUser actor, Long reservationId) {
        return read.execute(transaction -> {
            ReservationRow reservation = find(reservationId);
            participant(actor, reservation);
            LockedProduct product = products.findById(reservation.productId()).orElseThrow();
            return response(actor, reservation, product, arrangements.history(reservationId));
        });
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public CompletionResponse confirm(AuthenticatedUser actor, Long reservationId, String expectedContext) {
        if (expectedContext == null || expectedContext.isBlank() || expectedContext.length() > 100) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "expectedContext is required");
        }
        return ReservationTransactionRetry.execute(() -> write.execute(transaction -> {
            groups.lockGroup(reservationId);
            ReservationRow head = find(reservationId);
            LockedProduct product = products.lockById(head.productId()).orElseThrow();
            ReservationRow reservation = reservations.lockById(reservationId).orElseThrow();
            if (!Objects.equals(head.productId(), reservation.productId())) throw new IllegalStateException("Reservation product association changed");
            participant(actor, reservation);
            List<Row> versions = arrangements.lockVersions(reservationId);
            CompletionResponse before = response(actor, reservation, product, versions);
            if (!Objects.equals(before.confirmationContext(), expectedContext)) throw new ApiException(ErrorCode.COMPLETION_CONTEXT_CONFLICT);
            if ("COMPLETED".equals(reservation.status())) {
                if (product.listingStatus() != ListingStatus.SOLD || before.buyerConfirmedAt() == null || before.sellerConfirmedAt() == null) {
                    throw new ApiException(ErrorCode.COMPLETION_STATE_CONFLICT);
                }
                return before;
            }
            if (before.blockReason() != null) throw new ApiException(ErrorCode.COMPLETION_STATE_CONFLICT, before.blockReason());
            boolean buyer = Objects.equals(actor.id(), reservation.buyerId());
            if ((buyer ? before.buyerConfirmedAt() : before.sellerConfirmedAt()) != null) return before;
            receipts.confirm(ids.nextId(), actor.id(), reservationId, expectedContext);
            CompletionResponse current = response(actor, reservation, product, versions);
            if (current.buyerConfirmedAt() != null && current.sellerConfirmedAt() != null) {
                reservations.complete(reservationId);
                products.markSold(product.id());
                groups.completePartner(reservationId);
                period.open(reservationId);
                waitlist.advanceLocked(reservation.productId());
                receipts.audit(ids.nextId(), actor.id(), reservationId, "RESERVATION_COMPLETED", "context=" + expectedContext);
                for (Long recipient : List.of(reservation.buyerId(), reservation.sellerId())) {
                    publish(reservationId, recipient, "RESERVATION_COMPLETED", "双方已确认交易完成，您可以为对方留下评价。", expectedContext);
                }
            } else {
                Long recipient = buyer ? reservation.sellerId() : reservation.buyerId();
                publish(reservationId, recipient, "RESERVATION_COMPLETION_REQUESTED", "一方已确认交易完成，请核对当前交易状态。", expectedContext);
            }
            return response(actor, find(reservationId), products.findById(product.id()).orElseThrow(), versions);
        }));
    }

    private CompletionResponse response(AuthenticatedUser actor, ReservationRow reservation, LockedProduct product, List<Row> versions) {
        List<Row> effective = versions.stream().filter(row -> "CONFIRMED".equals(row.status())).toList();
        if (effective.size() > 1) throw new IllegalStateException("Multiple effective trade arrangements");
        Row arrangement = effective.isEmpty() ? null : effective.get(0);
        int latest = versions.stream().mapToInt(Row::versionNo).max().orElse(0);
        long cancellation = receipts.latestCancellation(reservation.id());
        String context = arrangement == null ? null : arrangement.id() + ":" + latest + ":" + cancellation;
        Instant buyerAt = null, sellerAt = null;
        if (context != null) {
            for (Receipt receipt : receipts.receipts(reservation.id(), context, reservation.buyerId(), reservation.sellerId())) {
                if (receipt.count() != 1) throw new IllegalStateException("Duplicate completion receipts for one context");
                if (Objects.equals(receipt.actorId(), reservation.buyerId())) buyerAt = instant(receipt.confirmedAt());
                else sellerAt = instant(receipt.confirmedAt());
            }
        }
        String blocked = null;
        if ("COMPLETED".equals(reservation.status())) blocked = "ALREADY_COMPLETED";
        else if (!"ACCEPTED".equals(reservation.status())) blocked = "RESERVATION_NOT_ACCEPTED";
        else if (product.listingStatus() != ListingStatus.LISTED) blocked = "PRODUCT_NOT_LISTED";
        else if (receipts.hasPendingCancellation(reservation.id())) blocked = "CANCELLATION_PENDING";
        else if (arrangement == null) blocked = "NO_CONFIRMED_ARRANGEMENT";
        else if (versions.stream().anyMatch(row -> "PENDING_CONFIRMATION".equals(row.status()) || "DRAFT".equals(row.status()))) blocked = "TRADE_PROPOSAL_PENDING";
        boolean alreadyConfirmed = Objects.equals(actor.id(), reservation.buyerId()) ? buyerAt != null : sellerAt != null;
        return new CompletionResponse(reservation.id(), reservation.status(), product.listingStatus().name(),
                arrangement == null ? null : arrangement.id(), context, buyerAt, sellerAt, instant(reservation.closedAt()),
                blocked == null && !alreadyConfirmed, blocked);
    }

    private ReservationRow find(Long id) {
        return reservations.findById(id).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
    }
    private void participant(AuthenticatedUser actor, ReservationRow row) {
        if (actor == null) throw new ApiException(ErrorCode.UNAUTHORIZED);
        if (!Objects.equals(actor.id(), row.buyerId()) && !Objects.equals(actor.id(), row.sellerId())) throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN);
    }
    private void publish(Long reservation, Long recipient, String type, String content, String context) {
        outbox.publishBusiness("RESERVATION", reservation, recipient, type, "交易完成通知", content,
                "completion:" + context + ":" + type + ":" + recipient);
    }
    private static Instant instant(LocalDateTime value) { return value == null ? null : value.toInstant(ZoneOffset.UTC); }
}

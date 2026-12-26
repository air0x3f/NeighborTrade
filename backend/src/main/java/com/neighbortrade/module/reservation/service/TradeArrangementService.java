package com.neighbortrade.module.reservation.service;
import com.neighbortrade.common.contract.Delivery;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.reservation.domain.TradeArrangementTerms;
import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.module.reservation.dto.TradeArrangementResponse;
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
import java.util.function.Supplier;

/** Immutable proposal content, explicit bilateral consent, and atomic replacement of the effective version. */
@Service
public class TradeArrangementService {
    private final com.neighbortrade.common.contract.ReservationGroupPort groups;
    private final TradeArrangementRepository arrangements;
    private final ReservationWriteRepository reservations;
    private final ProductWriteRepository products;
    private final NotificationOutboxService outbox;
    private final SnowflakeIdGenerator ids;
    private final TransactionTemplate transaction;

    public TradeArrangementService(TradeArrangementRepository arrangements, ReservationWriteRepository reservations,
            ProductWriteRepository products, NotificationOutboxService outbox, SnowflakeIdGenerator ids,
            PlatformTransactionManager manager, com.neighbortrade.common.contract.ReservationGroupPort groups) {
        this.groups=groups;
        this.arrangements = arrangements;
        this.reservations = reservations;
        this.products = products;
        this.outbox = outbox;
        this.ids = ids;
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public TradeArrangementResponse create(AuthenticatedUser actor, Long reservationId, CreateTradeArrangementRequest input) {
        if (input == null || input.expectedLatestVersion() == null || input.expectedLatestVersion() < 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "expectedLatestVersion must be a nonnegative integer");
        }
        return write(() -> {
            ReservationRow reservation = lockReservation(reservationId);
            participant(actor,reservation);
            accepted(reservation);
            if(input.spotId()!=null&&(!"IN_PERSON".equals(input.tradeMethod())||input.handoverAt()==null))
                throw new ApiException(ErrorCode.VALIDATION_ERROR);
            String location=input.spotId()==null?input.handoverLocation():arrangements.snapshot(input.spotId(),
                LocalDateTime.ofInstant(input.handoverAt(),java.time.ZoneOffset.UTC),
                input.handoverEndAt()==null?null:LocalDateTime.ofInstant(input.handoverEndAt(),java.time.ZoneOffset.UTC));
            TradeArrangementTerms terms = TradeArrangementTerms.fromInput(input.tradeMethod(), input.handoverAt(),
                location, input.shippingAddress(), input.contactNote(), input.importantTerms(), input.notes(), input.handoverEndAt());
            reservations.delivery(reservationId).requireMethod(terms.tradeMethod());
            List<Row> versions = arrangements.lockVersions(reservationId);
            int latest = versions.stream().mapToInt(Row::versionNo).max().orElse(0);
            if (input.expectedLatestVersion() != latest) throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_VERSION_CONFLICT);
            if (versions.stream().anyMatch(row -> "PENDING_CONFIRMATION".equals(row.status()) || "DRAFT".equals(row.status()))) {
                throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_STATE_CONFLICT, "Resolve the outstanding proposal before creating another version");
            }
            Row effective = effective(versions);
            boolean keyChange = effective == null || !terms.sameMaterialTerms(effective.terms()) || !Objects.equals(arrangements.spotId(effective.id()),input.spotId());
            if (!keyChange && Objects.equals(terms.notes(), effective.terms().notes())) {
                throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_STATE_CONFLICT, "No trade arrangement content changed");
            }
            LocalDateTime now = arrangements.now();
            long id = ids.nextId();
            if (!keyChange) {
                if (effective.buyerConfirmedAt() == null || effective.sellerConfirmedAt() == null) {
                    throw new IllegalStateException("Effective trade arrangement has no bilateral consent provenance");
                }
                arrangements.supersede(effective.id(), now);
            }
            arrangements.insert(id, reservationId, Math.addExact(latest, 1), actor.id(), terms, keyChange, effective, now);
            if(input.spotId()!=null)arrangements.bind(id,input.spotId());
            audit(actor, id, keyChange ? "TRADE_ARRANGEMENT_PROPOSED" : "TRADE_ARRANGEMENT_NOTES_UPDATED", reservationId, latest + 1);
            publish(id, other(reservation, actor.id()), keyChange ? "TRADE_ARRANGEMENT_PROPOSED" : "TRADE_ARRANGEMENT_NOTES_UPDATED",
                    keyChange ? "交易约定有新提案，请查看当前版本。" : "交易约定的普通备注已更新，重要约定保持不变。");
            return response(find(id));
        });
    }

    public List<TradeArrangementResponse> history(AuthenticatedUser actor, Long reservationId) {
        return read(() -> {
            participant(actor, reservation(reservationId));
            return arrangements.history(reservationId).stream().map(this::response).toList();
        });
    }

    public TradeArrangementResponse detail(AuthenticatedUser actor, Long id) {
        return read(() -> {
            Row row = find(id);
            participant(actor, reservation(row.reservationId()));
            return response(row);
        });
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public TradeArrangementResponse confirm(AuthenticatedUser actor, Long id) {
        return write(() -> {
            Locked locked = lock(actor, id);
            Row row = locked.target();
            if ("CONFIRMED".equals(row.status())) return response(row); // no new consent/audit/notification on retry
            if (!"PENDING_CONFIRMATION".equals(row.status()) || !row.keyChange()) {
                throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_STATE_CONFLICT);
            }
            boolean buyer = Objects.equals(actor.id(), locked.reservation().buyerId());
            if ((buyer ? row.buyerConfirmedAt() : row.sellerConfirmedAt()) != null) return response(row);
            var start = row.terms().handoverAt();
            if ("IN_PERSON".equals(row.terms().tradeMethod()) && start != null) {
                long buyerId = locked.reservation().buyerId();
                long sellerId = locked.reservation().sellerId();
                arrangements.lockScheduleParticipants(buyerId,sellerId);
                boolean finalConsent = (buyer ? row.sellerConfirmedAt() : row.buyerConfirmedAt()) != null;
                var end = row.terms().handoverEndAt();
                Long spot=arrangements.spotId(id);
                if(spot!=null&&!arrangements.snapshot(spot,start,end).equals(row.terms().handoverLocation()))
                    throw new ApiException(ErrorCode.CONFLICT,"公共点已变更，请重新约定");
                if (finalConsent && arrangements.hasScheduleConflict(row.reservationId(), buyerId, sellerId, start,
                        end == null ? start.plusMinutes(30) : end)) {
                    throw new ApiException(ErrorCode.HANDOVER_TIME_CONFLICT);
                }
            }
            LocalDateTime now = arrangements.now();
            arrangements.confirmParty(id, buyer, now);
            audit(actor, id, "TRADE_ARRANGEMENT_PARTY_CONFIRMED", row.reservationId(), row.versionNo());
            Row confirmed = find(id);
            if (confirmed.buyerConfirmedAt() != null && confirmed.sellerConfirmedAt() != null) {
                Row old = effective(locked.versions());
                if (old != null) arrangements.supersede(old.id(), now);
                arrangements.activate(id, now);
                audit(actor, id, "TRADE_ARRANGEMENT_CONFIRMED", row.reservationId(), row.versionNo());
                for (Long recipient : List.of(locked.reservation().buyerId(), locked.reservation().sellerId())) {
                    publish(id, recipient, "TRADE_ARRANGEMENT_CONFIRMED", "双方已确认交易约定，请查看生效版本。");
                }
            } else {
                publish(id, other(locked.reservation(), actor.id()), "TRADE_ARRANGEMENT_PARTY_CONFIRMED",
                        "一方已确认交易约定，请查看最新状态。");
            }
            return response(find(id));
        });
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public TradeArrangementResponse reject(AuthenticatedUser actor, Long id, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 1000) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Rejection reason must contain 1 to 1000 characters");
        }
        String normalized = reason.strip();
        return write(() -> {
            Locked locked = lock(actor, id);
            Row row = locked.target();
            if ("REJECTED".equals(row.status()) && normalized.equals(row.rejectionReason())) return response(row);
            if (!"PENDING_CONFIRMATION".equals(row.status())) throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_STATE_CONFLICT);
            arrangements.reject(id, normalized, arrangements.now());
            audit(actor, id, "TRADE_ARRANGEMENT_REJECTED", row.reservationId(), row.versionNo());
            publish(id, other(locked.reservation(), actor.id()), "TRADE_ARRANGEMENT_REJECTED", "交易约定提案已被拒绝或撤回，请查看当前版本。");
            return response(find(id));
        });
    }

    private Locked lock(AuthenticatedUser actor, Long id) {
        Row head = find(id); // routing lookup; recheck after acquiring the business locks
        ReservationRow reservation = lockReservation(head.reservationId());
        participant(actor, reservation);
        accepted(reservation);
        List<Row> versions = arrangements.lockVersions(reservation.id());
        Row target = versions.stream().filter(row -> row.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Trade arrangement association changed"));
        if (!Objects.equals(target.reservationId(), head.reservationId())) {
            throw new IllegalStateException("Trade arrangement reservation association changed");
        }
        return new Locked(reservation, versions, target);
    }

    private ReservationRow lockReservation(Long id) {
        groups.lockGroup(id);
        ReservationRow head = reservation(id);
        products.lockById(head.productId()).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        ReservationRow current = reservations.lockById(id).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        if (!Objects.equals(current.productId(), head.productId())) throw new IllegalStateException("Reservation product association changed");
        return current;
    }

    private ReservationRow reservation(Long id) {
        return reservations.findById(id).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    private Row find(Long id) {
        return arrangements.find(id).orElseThrow(() -> new ApiException(ErrorCode.TRADE_ARRANGEMENT_NOT_FOUND));
    }

    private Row effective(List<Row> versions) {
        List<Row> current = versions.stream().filter(row -> "CONFIRMED".equals(row.status())).toList();
        if (current.size() > 1) throw new IllegalStateException("Multiple effective trade arrangements");
        return current.isEmpty() ? null : current.get(0);
    }

    private void participant(AuthenticatedUser actor, ReservationRow reservation) {
        if (actor == null) throw new ApiException(ErrorCode.UNAUTHORIZED);
        if (!Objects.equals(actor.id(), reservation.buyerId()) && !Objects.equals(actor.id(), reservation.sellerId())) {
            throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN);
        }
    }

    private void accepted(ReservationRow reservation) {
        if (!"ACCEPTED".equals(reservation.status())) {
            throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_STATE_CONFLICT, "Trade arrangement writes require an accepted reservation");
        }
    }

    private Long other(ReservationRow reservation, Long actor) {
        return Objects.equals(actor, reservation.buyerId()) ? reservation.sellerId() : reservation.buyerId();
    }

    private void audit(AuthenticatedUser actor, Long id, String action, Long reservationId, int version) {
        arrangements.audit(ids.nextId(), actor.id(), id, action, "reservationId=" + reservationId + "; version=" + version);
    }

    private void publish(Long id, Long recipient, String type, String message) {
        outbox.publishBusiness("TRADE_ARRANGEMENT", id, recipient, type, "交易约定通知", message,
                "trade-arrangement:" + id + ":" + type + ":" + recipient);
    }

    private TradeArrangementResponse response(Row row) {
        TradeArrangementTerms terms = row.terms();
        return new TradeArrangementResponse(row.id(), row.reservationId(), row.versionNo(), row.status(), terms.tradeMethod(),
                instant(terms.handoverAt()), terms.handoverLocation(), terms.shippingAddress(), terms.contactNote(), terms.importantTerms(),
                terms.notes(), row.keyChange(), row.createdBy(), instant(row.buyerConfirmedAt()), instant(row.sellerConfirmedAt()),
                instant(row.confirmedAt()), instant(row.supersededAt()), row.rejectionReason(), instant(row.createdAt()),
                instant(row.updatedAt()), instant(terms.handoverEndAt()));
    }

    private <T> T write(Supplier<T> operation) {
        return ReservationTransactionRetry.execute(() -> transaction.execute(status -> operation.get()));
    }

    private <T> T read(Supplier<T> operation) {
        TransactionTemplate readOnly = new TransactionTemplate(transaction.getTransactionManager(), transaction);
        readOnly.setReadOnly(true);
        return readOnly.execute(status -> operation.get());
    }

    private static Instant instant(LocalDateTime value) { return value == null ? null : value.toInstant(ZoneOffset.UTC); }
    private record Locked(ReservationRow reservation, List<Row> versions, Row target) { }
}

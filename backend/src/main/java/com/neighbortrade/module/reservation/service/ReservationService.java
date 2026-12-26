package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.repository.ProductImageWriteRepository;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.product.service.AuditLogService;
import com.neighbortrade.module.product.service.ImageFormatDetector;
import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.module.reservation.dto.ReservationDetailResponse;
import com.neighbortrade.module.reservation.dto.ReservationImageResponse;
import com.neighbortrade.module.reservation.dto.ReservationSnapshotResponse;
import com.neighbortrade.module.reservation.dto.ReservationSummaryResponse;
import com.neighbortrade.module.reservation.repository.ReservationQueryRepository;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import com.neighbortrade.module.reservation.repository.ExchangeRepository;

@Service
public class ReservationService {
    private final com.neighbortrade.common.contract.ReservationGroupPort groups;

    private static final ZoneOffset DB_ZONE = ZoneOffset.UTC;
    private static final String TIMEOUT_TASK = "RESERVATION_RESPONSE_TIMEOUT";
    private static final String BUSINESS_TYPE = "RESERVATION";

    private final TransactionTemplate transactionTemplate;
    private final ProductWriteRepository productWriteRepository;
    private final ProductReadRepository productReadRepository;
    private final ProductImageWriteRepository imageWriteRepository;
    private final ProductImageStorage imageStorage;
    private final ReservationWriteRepository reservationWriteRepository;
    private final ReservationQueryRepository reservationQueryRepository;
    private final ReservationSnapshotImageService snapshotImageService;
    private final ReservationSnapshotCleanupService snapshotCleanupService;
    private final NotificationOutboxService notificationOutboxService;
    private final ScheduledTaskRepository taskRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final AuditLogService auditLogService;
    private final UserRepository userRepository;
    private final WaitlistService waitlist;
    private final ExchangeRepository coordination;
    private final Clock clock = Clock.systemUTC();

    public ReservationService(PlatformTransactionManager transactionManager,
                              ProductWriteRepository productWriteRepository,
                              ProductReadRepository productReadRepository,
                              ProductImageWriteRepository imageWriteRepository,
                              ProductImageStorage imageStorage,
                              ReservationWriteRepository reservationWriteRepository,
                              ReservationQueryRepository reservationQueryRepository,
                              ReservationSnapshotImageService snapshotImageService,
                              ReservationSnapshotCleanupService snapshotCleanupService,
                              NotificationOutboxService notificationOutboxService,
                              ScheduledTaskRepository taskRepository,
                              SnowflakeIdGenerator idGenerator,
                              AuditLogService auditLogService,
                              UserRepository userRepository, com.neighbortrade.common.contract.ReservationGroupPort groups,
                              WaitlistService waitlist, ExchangeRepository coordination) {
        this.groups=groups;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.waitlist = waitlist;
        this.coordination = coordination;
        this.productWriteRepository = productWriteRepository;
        this.productReadRepository = productReadRepository;
        this.imageWriteRepository = imageWriteRepository;
        this.imageStorage = imageStorage;
        this.reservationWriteRepository = reservationWriteRepository;
        this.reservationQueryRepository = reservationQueryRepository;
        this.snapshotImageService = snapshotImageService;
        this.snapshotCleanupService = snapshotCleanupService;
        this.notificationOutboxService = notificationOutboxService;
        this.taskRepository = taskRepository;
        this.idGenerator = idGenerator;
        this.auditLogService = auditLogService;
        this.userRepository = userRepository;
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public ReservationDetailResponse create(AuthenticatedUser actor,
                                            Long productId,
                                            String requestMessage) {
        return createWithSnapshots(actor, copied -> createInTransaction(actor, productId, requestMessage, null, true, utcNow().plusHours(24), copied));
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public ReservationDetailResponse claimWaitlist(AuthenticatedUser actor, long entry) {
        long product = ExchangeRepository.id(waitlist.owned(actor.id(), entry), "product_id");
        return createWithSnapshots(actor, copied -> {
            productWriteRepository.lockById(product).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
            var row = waitlist.owned(actor.id(), entry);
            if (row.get("reservation_id") != null) return ExchangeRepository.id(row, "reservation_id");
            return createInTransaction(actor, product, null, entry, true, utcNow().plusHours(24), copied);
        });
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public ReservationDetailResponse createBundle(AuthenticatedUser actor, List<Long> requested, String message, UUID key) {
        var ids = new TreeSet<>(requested);
        if (ids.size() < 2 || ids.size() > 5 || ids.size() != requested.size() || key == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR);
        }
        String requestMessage = normalizeMessage(message);
        return createWithSnapshots(actor, copied -> {
            Long seller = null;
            for (long product : ids) {
                var item = productWriteRepository.lockById(product).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
                if (seller != null && !seller.equals(item.sellerId())) {
                    throw new ApiException(ErrorCode.VALIDATION_ERROR, "Bundle products must have the same seller");
                }
                seller = item.sellerId();
            }
            coordination.one("SELECT id FROM users WHERE id=? FOR UPDATE", actor.id());
            var existing = coordination.rows("SELECT id FROM reservation_bundles WHERE buyer_id=? AND idempotency_key=?", actor.id(), key.toString());
            if (!existing.isEmpty()) {
                long primary = ExchangeRepository.id(existing.get(0), "id");
                var original = coordination.rows("SELECT r.product_id FROM reservation_bundle_items i JOIN reservations r ON r.id=i.reservation_id WHERE i.bundle_id=? ORDER BY r.product_id", primary)
                        .stream().map(row -> ExchangeRepository.id(row, "product_id")).toList();
                var head = coordination.one("SELECT request_message FROM reservations WHERE id=?", primary);
                if (!original.equals(List.copyOf(ids)) || !Objects.equals(head.get("request_message"), requestMessage)) {
                    throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
                }
                return primary;
            }
            LocalDateTime respondsBy = utcNow().plusHours(24);
            var legs = new ArrayList<Long>();
            for (long product : ids) {
                legs.add(createInTransaction(actor, product, requestMessage, null, legs.isEmpty(), respondsBy, copied));
            }
            reservationWriteRepository.freezeDelivery(legs);
            long primary = legs.get(0);
            coordination.change("INSERT INTO reservation_bundles (id,buyer_id,idempotency_key) VALUES (?,?,?)", primary, actor.id(), key.toString());
            for (long leg : legs) coordination.change("INSERT INTO reservation_bundle_items(bundle_id,reservation_id) VALUES (?,?)", primary, leg);
            return primary;
        });
    }

    /** Link the demand under the very same locks and compensation policy as a normal request. */
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public long fromDemand(AuthenticatedUser buyer,long product,Runnable validate,java.util.function.LongConsumer bind) {
        return createWithSnapshots(buyer,copied->{
            productWriteRepository.lockById(product).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
            validate.run();
            long trade=createInTransaction(buyer,product,null,null,true,utcNow().plusHours(24),copied);
            bind.accept(trade);
            return trade;
        }).summary().id();
    }

    public List<ReservationDetailResponse> bundleItems(AuthenticatedUser actor, long reservationId) {
        detail(actor, reservationId);
        return coordination.rows("""
                SELECT other.reservation_id FROM reservation_bundle_items item
                JOIN reservation_bundle_items other ON other.bundle_id=item.bundle_id
                WHERE item.reservation_id=? ORDER BY (other.reservation_id=item.bundle_id) DESC,other.reservation_id
                """, reservationId).stream().map(row -> detail(actor, ExchangeRepository.id(row, "reservation_id"))).toList();
    }

    public List<java.util.Map<String,Object>> bundleOptions(long product,long buyer) {
        return coordination.rows("""
                SELECT p.id,p.title,p.price,p.intent_type,p.trade_version AS tradeVersion,p.negotiable,p.bundle_offer AS bundleOffer FROM products anchor JOIN products p ON p.seller_id=anchor.seller_id
                JOIN categories c ON c.id=p.category_id JOIN users u ON u.id=p.seller_id
                WHERE anchor.id=? AND p.seller_id<>? AND %s AND %s AND anchor.audit_status='APPROVED' AND anchor.listing_status='LISTED'
                  AND p.id<>anchor.id AND p.audit_status='APPROVED' AND p.listing_status='LISTED' AND p.intent_type<>'EXCHANGE'
                  AND u.status='ACTIVE' AND c.is_active=1 AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.active_product_id=p.id)
                  AND NOT EXISTS (SELECT 1 FROM reservation_waitlist w WHERE w.product_id=p.id AND w.status IN ('WAITING','OFFERED'))
                ORDER BY p.id DESC LIMIT 50
                """.formatted(com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(buyer),com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(buyer).replace("p.","anchor.")),product,buyer);
    }

    private ReservationDetailResponse createWithSnapshots(AuthenticatedUser actor, Function<List<String>, Long> create) {
        Long reservationId;
        for (int attempt = 1; ; attempt++) {
            List<String> copiedObjectKeys = new ArrayList<>();
            try {
                reservationId = transactionTemplate.execute(status ->
                        create.apply(copiedObjectKeys));
                break;
            } catch (DuplicateKeyException ex) {
                snapshotCleanupService.cleanupIfUnreferenced(copiedObjectKeys);
                throw new ApiException(ErrorCode.RESERVATION_ALREADY_ACTIVE);
            } catch (RuntimeException ex) {
                // The transaction has already rolled back when execute throws.
                // Never reuse it; every retry starts with an empty key list and
                // a brand-new transaction.
                snapshotCleanupService.cleanupIfUnreferenced(copiedObjectKeys);
                if (!ReservationTransactionRetry.isRetryableLockFailure(ex)
                        || attempt >= ReservationTransactionRetry.MAX_ATTEMPTS) {
                    throw ex;
                }
            }
        }
        // The transaction has committed. Do not run file compensation if the
        // follow-up read itself fails.
        return detail(actor, reservationId);
    }

    private Long createInTransaction(AuthenticatedUser actor,
                                     Long productId,
                                     String requestMessage,
                                     Long waitlistEntry,
                                     boolean primary,
                                     LocalDateTime respondByAt,
                                     List<String> copiedObjectKeys) {
        long leg=createLeg(actor,productId,requestMessage,waitlistEntry,primary,respondByAt,copiedObjectKeys,false);
        if(primary) reservationWriteRepository.freezeDelivery(List.of(leg));
        return leg;
    }

    /** Internal only. The offer transaction owns sorted product locks and the current round. */
    @Transactional(propagation=Propagation.MANDATORY)
    public List<Long> agreed(AuthenticatedUser buyer, List<Long> items, long deal) {
        var products=new TreeSet<>(items);
        if(products.isEmpty() || products.size()>5 || products.size()!=items.size())throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var copied=new ArrayList<String>();
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization(){
                @Override public void afterCompletion(int status){
                    if(status!=STATUS_COMMITTED) snapshotCleanupService.cleanupIfUnreferenced(copied);
                }
            });
        List<Long> legs=new ArrayList<>();
        var respondBy=utcNow().plusHours(24);
        for(long product:products) legs.add(createLeg(buyer,product,null,null,false,respondBy,copied,true));
        if(legs.size()>1){
            long root=legs.get(0);
            coordination.change("INSERT INTO reservation_bundles(id,buyer_id,idempotency_key) VALUES(?,?,?)",
                root,buyer.id(),UUID.nameUUIDFromBytes(("deal:"+deal).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
            for(long leg:legs)coordination.change("INSERT INTO reservation_bundle_items(bundle_id,reservation_id) VALUES (?,?)",root,leg);
        }
        reservationWriteRepository.freezeDelivery(legs);
        return legs;
    }

    private Long createLeg(AuthenticatedUser actor,Long productId,String requestMessage,Long waitlistEntry,
                           boolean primary,LocalDateTime respondByAt,List<String> copiedObjectKeys,boolean agreed) {
        ProductWriteRepository.LockedProduct lockedProduct = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ProductReadRepository.ProductDetailRow product = productReadRepository.findDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (Objects.equals(lockedProduct.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.RESERVATION_SELF_NOT_ALLOWED);
        }
        UserEntity buyer = userRepository.findWithRolesById(actor.id())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED));
        if (buyer.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE,
                    "Buyer account is not active");
        }
        if (product.sellerStatus() != UserStatus.ACTIVE ||
                !coordination.rows("SELECT id FROM account_closures WHERE active_owner IN (?,?) FOR SHARE",
                        actor.id(),lockedProduct.sellerId()).isEmpty()) {
            throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE,
                    "Seller account is not active");
        }
        if (!product.categoryActive()) {
            throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE,
                    "Product category is not active");
        }
        if (product.auditStatus() != AuditStatus.APPROVED
                || product.listingStatus() != ListingStatus.LISTED) {
            throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE);
        }
        if (product.hasActiveReservation()
                || reservationWriteRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.RESERVATION_ALREADY_ACTIVE);
        }

        long reservationId = idGenerator.nextId();
        if("EXCHANGE".equals(product.intentType()))throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE,"请通过完整换物提案处理纯交换物品");
        waitlist.requirePriority(productId, actor.id(), waitlistEntry);
        long snapshotId = idGenerator.nextId();
        List<ProductImageWriteRepository.ImageRow> sourceImages =
                imageWriteRepository.findByProductId(productId);
        List<ReservationSnapshotImageService.CopiedImage> copiedImages = new ArrayList<>();
        for (ProductImageWriteRepository.ImageRow sourceImage : sourceImages) {
            copiedImages.add(snapshotImageService.copy(
                    reservationId, sourceImage, copiedObjectKeys));
        }

        if(agreed) reservationWriteRepository.insertAgreed(reservationId,productId,actor.id(),product.sellerId(),respondByAt);
        else reservationWriteRepository.insert(
                reservationId,
                productId,
                actor.id(),
                product.sellerId(),
                normalizeMessage(requestMessage),
                respondByAt);
        reservationWriteRepository.insertSnapshot(
                snapshotId,
                reservationId,
                productId,
                product.sellerId(),
                product.categoryName(),
                product.title(),
                product.description(),
                product.price(),
                product.conditionCode().name(),
                product.defects(),
                product.usageDescription(),
                product.repairHistory(),
                product.provinceCode(),
                product.cityCode(),
                product.districtCode(),
                product.locationText());
        reservationWriteRepository.captureSnapshotIntent(snapshotId,productId);

        for (ReservationSnapshotImageService.CopiedImage image : copiedImages) {
            reservationWriteRepository.insertSnapshotImage(
                    idGenerator.nextId(),
                    snapshotId,
                    "LOCAL",
                    image.objectKey(),
                    image.mimeType(),
                    image.fileSizeBytes(),
                    image.widthPx(),
                    image.heightPx(),
                    image.sortOrder());
        }

        if (waitlistEntry != null) waitlist.claimed(waitlistEntry, reservationId);
        if (primary) {
            taskRepository.insert(
                idGenerator.nextId(),
                TIMEOUT_TASK,
                BUSINESS_TYPE,
                reservationId,
                respondByAt,
                "reservation-timeout:" + reservationId);

            notificationOutboxService.publish(
                product.sellerId(),
                reservationId,
                "RESERVATION_CREATED",
                "新的预约申请",
                "您有一个新的商品预约申请，请在24小时内处理。",
                "reservation-created:" + reservationId + ":seller");
        }

        auditLogService.recordReservation(
                actor.id(),
                agreed ? "NEGOTIATED_ACCEPTED" : "RESERVATION_CREATED",
                reservationId,
                "result=SUCCESS; productId=" + productId + "; buyerId=" + actor.id()
                        + "; sellerId=" + product.sellerId() + (agreed ? "; status=ACCEPTED" : "; status=PENDING"));
        return reservationId;
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public ReservationDetailResponse accept(AuthenticatedUser actor,
                                            Long reservationId,
                                            String message) {
        groups.requireStandalone(reservationId);
        MutationResult result = mutate(
                actor, reservationId, Mutation.ACCEPT, normalizeMessage(message), null);
        if (result.expired()) {
            throw new ApiException(ErrorCode.RESERVATION_RESPONSE_EXPIRED);
        }
        return detail(actor, reservationId);
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public ReservationDetailResponse reject(AuthenticatedUser actor,
                                            Long reservationId,
                                            String reason) {
        groups.requireStandalone(reservationId);
        MutationResult result = mutate(
                actor, reservationId, Mutation.REJECT, normalizeMessage(reason), null);
        if (result.expired()) {
            throw new ApiException(ErrorCode.RESERVATION_RESPONSE_EXPIRED);
        }
        return detail(actor, reservationId);
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public ReservationDetailResponse withdraw(AuthenticatedUser actor,
                                              Long reservationId,
                                              String reason) {
        groups.requireStandalone(reservationId);
        MutationResult result = mutate(
                actor, reservationId, Mutation.WITHDRAW, null, requireReason(reason));
        if (result.expired()) {
            throw new ApiException(ErrorCode.RESERVATION_RESPONSE_EXPIRED);
        }
        return detail(actor, reservationId);
    }

    private MutationResult mutate(AuthenticatedUser actor,
                                  Long reservationId,
                                  Mutation mutation,
                                  String message,
                                  String reason) {
        for (int attempt = 1; ; attempt++) {
            try {
                // Re-read the head on every attempt: the reservation may have
                // changed while the previous transaction was rolling back.
                ReservationWriteRepository.ReservationRow head = reservationWriteRepository
                        .findById(reservationId)
                        .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
                return transactionTemplate.execute(status -> {
                    groups.lockGroup(reservationId);
                    ProductWriteRepository.LockedProduct product = productWriteRepository
                            .lockById(head.productId())
                            .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
                    ReservationWriteRepository.ReservationRow reservation = reservationWriteRepository
                            .lockById(reservationId)
                            .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
                    if (!Objects.equals(product.id(), reservation.productId())) {
                        throw new ApiException(ErrorCode.RESERVATION_STATE_CONFLICT);
                    }

                    if (mutation == Mutation.ACCEPT || mutation == Mutation.REJECT) {
                        if (!Objects.equals(reservation.sellerId(), actor.id())) {
                            throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN,
                                    "Only the product seller can respond to this reservation");
                        }
                    } else if (!Objects.equals(reservation.buyerId(), actor.id())) {
                        throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN,
                                "Only the reservation buyer can withdraw it");
                    }

                    if (expireIfDue(reservation)) {
                        return new MutationResult(true);
                    }
                    if (!"PENDING".equals(reservation.status())) {
                        throw new ApiException(ErrorCode.RESERVATION_STATE_CONFLICT);
                    }

                    if (mutation == Mutation.ACCEPT) {
                        reservationWriteRepository.accept(reservationId, message);
                        groups.transitionPartner(reservationId, "PENDING", "ACCEPTED", message);
                        notificationOutboxService.publish(
                                reservation.buyerId(),
                                reservationId,
                                "RESERVATION_ACCEPTED",
                                "预约已被卖家接受",
                                "卖家已接受您的预约，请继续确认交易安排。",
                                "reservation-accepted:" + reservationId + ":buyer");
                        auditLogService.recordReservation(
                                actor.id(), "RESERVATION_ACCEPTED", reservationId,
                                "result=SUCCESS; status=ACCEPTED");
                    } else if (mutation == Mutation.REJECT) {
                        String closeReason = message == null || message.isBlank()
                                ? "卖家拒绝了预约" : message;
                        reservationWriteRepository.reject(reservationId, message, closeReason);
                        groups.transitionPartner(reservationId, "PENDING", "REJECTED", closeReason);
                        waitlist.advanceLocked(reservation.productId());
                        notificationOutboxService.publish(
                                reservation.buyerId(),
                                reservationId,
                                "RESERVATION_REJECTED",
                                "预约已被卖家拒绝",
                                "卖家拒绝了您的预约。",
                                "reservation-rejected:" + reservationId + ":buyer");
                        auditLogService.recordReservation(
                                actor.id(), "RESERVATION_REJECTED", reservationId,
                                "result=SUCCESS; status=REJECTED; reason=" + closeReason);
                    } else {
                        reservationWriteRepository.withdraw(reservationId, reason);
                        groups.transitionPartner(reservationId, "PENDING", "CANCELLED", reason);
                        waitlist.advanceLocked(reservation.productId());
                        notificationOutboxService.publish(
                                reservation.sellerId(),
                                reservationId,
                                "RESERVATION_WITHDRAWN",
                                "买家撤回了预约",
                                "买家撤回了预约申请。",
                                "reservation-withdrawn:" + reservationId + ":seller");
                        auditLogService.recordReservation(
                                actor.id(), "RESERVATION_WITHDRAWN", reservationId,
                                "result=SUCCESS; status=CANCELLED; reason=" + reason);
                    }
                    return new MutationResult(false);
                });
            } catch (RuntimeException ex) {
                if (!ReservationTransactionRetry.isRetryableLockFailure(ex)
                        || attempt >= ReservationTransactionRetry.MAX_ATTEMPTS) {
                    throw ex;
                }
            }
        }
    }

    public void expireFromTask(Long reservationId) {
        ReservationTransactionRetry.execute(() -> {
            transactionTemplate.executeWithoutResult(status -> expireInTransaction(reservationId));
            return null;
        });
    }

    private void expireInTransaction(Long reservationId) {
        ReservationWriteRepository.ReservationRow head = reservationWriteRepository
                .findById(reservationId).orElse(null);
        if (head == null) {
            return;
        }
        groups.lockGroup(reservationId);
        productWriteRepository.lockById(head.productId());
        ReservationWriteRepository.ReservationRow reservation = reservationWriteRepository
                .lockById(reservationId).orElse(null);
        if (reservation == null) {
            return;
        }
        expireIfDue(reservation);
    }

    private boolean expireIfDue(ReservationWriteRepository.ReservationRow reservation) {
        if (!"PENDING".equals(reservation.status())) {
            return false;
        }
        LocalDateTime now = utcNow();
        if (reservation.respondByAt() != null && !now.isBefore(reservation.respondByAt())) {
            reservationWriteRepository.expire(reservation.id(), "卖家24小时内未处理，预约已过期");
            groups.transitionPartner(reservation.id(), "PENDING", "EXPIRED", "卖家24小时内未处理，预约已过期");
            waitlist.advanceLocked(reservation.productId());
            notificationOutboxService.publish(
                    reservation.buyerId(),
                    reservation.id(),
                    "RESERVATION_EXPIRED",
                    "预约已过期",
                    "卖家未在24小时内处理预约，预约已过期。",
                    "reservation-expired:" + reservation.id() + ":buyer");
            notificationOutboxService.publish(
                    reservation.sellerId(),
                    reservation.id(),
                    "RESERVATION_EXPIRED",
                    "预约已过期",
                    "您未在24小时内处理预约，预约已过期。",
                    "reservation-expired:" + reservation.id() + ":seller");
            auditLogService.recordReservationSystem(
                    "RESERVATION_EXPIRED", reservation.id(),
                    "result=SUCCESS; status=EXPIRED; reason=SELLER_RESPONSE_TIMEOUT");
            return true;
        }
        return false;
    }

    public SnapshotImageContent snapshotImage(AuthenticatedUser actor,
                                              Long reservationId,
                                              Long imageId) {
        if (reservationId == null || reservationId <= 0 || imageId == null || imageId <= 0) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        ReservationQueryRepository.SnapshotImageRow image = reservationQueryRepository
                .findSnapshotImage(reservationId, imageId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        boolean participant = Objects.equals(image.buyerId(), actor.id())
                || Objects.equals(image.sellerId(), actor.id());
        boolean admin = actor.roles().contains("ADMIN");
        if (!participant && !admin) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        ProductImageStorage.StoredImageContent stored = imageStorage.load(
                        image.storageProvider(), image.bucketName(), image.objectKey())
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        String mimeType = ImageFormatDetector.detect(stored.bytes())
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        return new SnapshotImageContent(stored.bytes(), mimeType);
    }

    public ReservationDetailResponse detail(AuthenticatedUser actor, Long reservationId) {
        ReservationQueryRepository.ReservationSummaryRow summary = reservationQueryRepository
                .findSummary(reservationId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        boolean participant = Objects.equals(summary.buyerId(), actor.id())
                || Objects.equals(summary.sellerId(), actor.id());
        boolean admin = actor.roles().contains("ADMIN");
        if (!participant && !admin) {
            throw new ApiException(ErrorCode.RESERVATION_NOT_FOUND);
        }
        ReservationQueryRepository.SnapshotRow snapshot = reservationQueryRepository
                .findSnapshot(reservationId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
        List<ReservationImageResponse> images = reservationQueryRepository
                .findImages(snapshot.id()).stream()
                .map(image -> new ReservationImageResponse(
                        image.id(),
                        "/api/reservations/" + reservationId
                                + "/snapshot-images/" + image.id() + "/content",
                        image.mimeType(), image.fileSizeBytes(),
                        image.widthPx(), image.heightPx(), image.sortOrder()))
                .toList();
        ReservationSnapshotResponse snapshotResponse = new ReservationSnapshotResponse(
                snapshot.id(),
                snapshot.productId(),
                snapshot.sellerId(),
                snapshot.categoryName(),
                snapshot.title(),
                snapshot.description(),
                snapshot.price(),
                snapshot.conditionCode(),
                snapshot.defects(),
                snapshot.usageDescription(),
                snapshot.repairHistory(),
                snapshot.provinceCode(),
                snapshot.cityCode(),
                snapshot.districtCode(),
                snapshot.locationText(),
                toInstant(snapshot.capturedAt()),
                images, snapshot.intentType(),snapshot.exchangeTerms());
        return new ReservationDetailResponse(
                toSummary(summary),
                summary.requestMessage(),
                summary.responseMessage(),
                summary.closeReason(),
                toInstant(summary.respondedAt()),
                snapshotResponse);
    }

    public PageResponse<ReservationSummaryResponse> myReservations(AuthenticatedUser actor,
                                                                   String role,
                                                                   String status,
                                                                   int page,
                                                                   int size) {
        String normalizedRole = role == null ? null : role.trim().toUpperCase(Locale.ROOT);
        if (normalizedRole != null && (normalizedRole.isBlank() || normalizedRole.equals("ALL"))) {
            normalizedRole = null;
        }
        if (normalizedRole != null
                && !normalizedRole.equals("BUYER") && !normalizedRole.equals("SELLER")) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "role must be BUYER, SELLER or ALL");
        }
        String normalizedStatus = status == null ? null : status.trim().toUpperCase(Locale.ROOT);
        if (normalizedStatus != null && !normalizedStatus.isBlank()
                && !List.of("PENDING", "ACCEPTED", "CANCEL_PENDING", "PLATFORM_REVIEW", "REJECTED", "EXPIRED", "CANCELLED", "COMPLETED", "FORCE_TERMINATED")
                .contains(normalizedStatus)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "unsupported reservation status");
        }
        PageResponse<ReservationQueryRepository.ReservationSummaryRow> pageResult =
                reservationQueryRepository.findMyPage(
                        actor.id(), normalizedRole, normalizedStatus, page, size);
        return PageResponse.of(
                pageResult.content().stream().map(this::toSummary).toList(),
                pageResult.page(), pageResult.size(), pageResult.totalElements());
    }

    private ReservationSummaryResponse toSummary(ReservationQueryRepository.ReservationSummaryRow row) {
        return new ReservationSummaryResponse(
                row.id(),
                row.productId(),
                row.buyerId(),
                row.sellerId(),
                row.buyerDisplayName(),
                row.sellerDisplayName(),
                row.status(),
                row.snapshotTitle(),
                row.snapshotPrice(),
                toInstant(row.createdAt()),
                toInstant(row.respondByAt()),
                toInstant(row.acceptedAt()),
                toInstant(row.closedAt()));
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), DB_ZONE);
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(DB_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    private static String normalizeMessage(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 1000) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "message must not exceed 1000 characters");
        }
        return trimmed;
    }

    private static String requireReason(String value) {
        String reason = normalizeMessage(value);
        if (reason == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "withdraw reason is required");
        }
        return reason;
    }

    private enum Mutation {
        ACCEPT,
        REJECT,
        WITHDRAW
    }

    private record MutationResult(boolean expired) {
    }

    public record SnapshotImageContent(byte[] bytes, String mimeType) {
    }
}

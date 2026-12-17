package com.neighbortrade.module.review.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository.ReservationRow;
import com.neighbortrade.module.reservation.service.ReservationTransactionRetry;
import com.neighbortrade.module.review.dto.ReviewResponse;
import com.neighbortrade.module.review.dto.ReviewSummaryResponse;
import com.neighbortrade.module.review.repository.ReviewRepository;
import com.neighbortrade.module.review.repository.ReviewRepository.Row;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class ReviewService {
    private final com.neighbortrade.common.contract.ReservationGroupPort groups;
    private final com.neighbortrade.module.review.community.ReviewPeriods periods;
    private final ReviewRepository reviews;
    private final ReservationWriteRepository reservations;
    private final ProductWriteRepository products;
    private final SnowflakeIdGenerator ids;
    private final NotificationOutboxService outbox;
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    public ReviewService(ReviewRepository reviews, ReservationWriteRepository reservations, ProductWriteRepository products,
            SnowflakeIdGenerator ids, NotificationOutboxService outbox, PlatformTransactionManager manager, com.neighbortrade.common.contract.ReservationGroupPort groups, com.neighbortrade.module.review.community.ReviewPeriods periods) {
        this.periods=periods;
        this.groups=groups;
        this.reviews = reviews; this.reservations = reservations; this.products = products; this.ids = ids; this.outbox = outbox;
        write = new TransactionTemplate(manager); write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        read = new TransactionTemplate(manager); read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ); read.setReadOnly(true);
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public ReviewResponse create(AuthenticatedUser actor, Long reservationId, Integer rating, String content) {
        return create(actor,reservationId,new com.neighbortrade.module.review.dto.CreateReviewRequest(rating,content));
    }

    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public ReviewResponse create(AuthenticatedUser actor,Long reservationId,com.neighbortrade.module.review.dto.CreateReviewRequest request){
        Integer rating=request.rating();
        String content=request.content();
        if (rating == null || rating < 1 || rating > 5 || (content != null && content.length() > 2000)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Rating must be 1 to 5 and content at most 2000 characters");
        }
        String normalized = content == null || content.isBlank() ? null : content.strip();
        return ReservationTransactionRetry.execute(() -> write.execute(transaction -> {
            groups.lockGroup(reservationId);
            ReservationRow head = find(reservationId);
            var product = products.lockById(head.productId()).orElseThrow();
            ReservationRow reservation = reservations.lockById(reservationId).orElseThrow();
            if (!Objects.equals(head.productId(), reservation.productId())) throw new IllegalStateException("Reservation product association changed");
            participant(actor, reservation);
            if (!"COMPLETED".equals(reservation.status()) || product.listingStatus() != ListingStatus.SOLD) throw new ApiException(ErrorCode.REVIEW_NOT_ALLOWED);
            Long reviewee = Objects.equals(actor.id(), reservation.buyerId()) ? reservation.sellerId() : reservation.buyerId();
            Row existing = reviews.findByReviewer(reservationId, actor.id()).orElse(null);
            if (existing != null) {
                if (!Objects.equals(existing.revieweeId(), reviewee)) throw new IllegalStateException("Existing review has an invalid recipient");
                if (existing.createdAt().isBefore(reservation.closedAt())) throw new IllegalStateException("Existing review predates transaction completion");
                if (existing.rating() != rating || !Objects.equals(existing.content(), normalized)) throw new ApiException(ErrorCode.REVIEW_ALREADY_EXISTS);
                periods.retry(existing.id(),request);
                return response(existing);
            }
            groups.requirePrimary(reservationId);
            boolean blind=periods.before(reservationId,actor.id(),request);
            long id = ids.nextId();
            reviews.insert(id, reservationId, actor.id(), reviewee, rating, normalized);
            if(blind)periods.record(reservationId,id,request);
            reviews.audit(ids.nextId(), actor.id(), id);
            outbox.publishBusiness("REVIEW", id, reviewee, "REVIEW_RECEIVED", "收到交易评价", "对方已评价，请前往评价中心查看进度。", "review:" + id + ":received:" + reviewee);
            return response(reviews.findByReviewer(reservationId, actor.id()).orElseThrow());
        }));
    }

    public List<ReviewResponse> forReservation(AuthenticatedUser actor, Long reservationId) {
        return read.execute(transaction -> {
            participant(actor, find(reservationId));
            boolean visible=periods.visible(reservationId);
            return reviews.forReservation(reservationId).stream().filter(row->visible||row.reviewerId().equals(actor.id())).map(this::response).toList();
        });
    }

    public PageResponse<ReviewResponse> mine(AuthenticatedUser actor, String direction, int page, int size) {
        if (actor == null) throw new ApiException(ErrorCode.UNAUTHORIZED);
        String normalized = direction == null ? "RECEIVED" : direction.toUpperCase(Locale.ROOT).strip();
        if ((!normalized.equals("RECEIVED") && !normalized.equals("SENT")) || page < 0 || size < 1 || size > 50) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "direction must be RECEIVED or SENT; page >= 0; size 1 to 50");
        }
        return read.execute(transaction -> {
            var rows = reviews.mine(actor.id(), normalized.equals("RECEIVED"), page, size);
            return PageResponse.of(rows.content().stream().map(this::response).toList(), rows.page(), rows.size(), rows.totalElements());
        });
    }

    public ReviewSummaryResponse summary(Long userId) {
        return read.execute(transaction -> reviews.summary(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)));
    }

    private ReservationRow find(Long id) { return reservations.findById(id).orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND)); }
    private void participant(AuthenticatedUser actor, ReservationRow reservation) {
        if (actor == null) throw new ApiException(ErrorCode.UNAUTHORIZED);
        if (!Objects.equals(actor.id(), reservation.buyerId()) && !Objects.equals(actor.id(), reservation.sellerId())) throw new ApiException(ErrorCode.RESERVATION_FORBIDDEN);
    }
    private ReviewResponse response(Row row) {
        return new ReviewResponse(row.id(), row.reservationId(), row.reviewerId(), row.revieweeId(), row.rating(), row.content(), row.createdAt().toInstant(ZoneOffset.UTC));
    }
}

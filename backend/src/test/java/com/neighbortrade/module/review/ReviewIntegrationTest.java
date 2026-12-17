package com.neighbortrade.module.review;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.review.dto.ReviewResponse;
import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.sql.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReviewIntegrationTest extends CompletedTradeFixture {
    @Test void acceptedReservationCannotBeReviewedBeforePhysicalCompletion() {
        arrange();
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "too early")).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.REVIEW_NOT_ALLOWED));
        completions.confirm(actor(buyer), reservation, context());
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "still too early")).isInstanceOf(ApiException.class);
    }
    @Test void completedReservationWithoutSoldProductCannotBeReviewed() {
        jdbc.update("UPDATE reservations SET status='COMPLETED',closed_at=UTC_TIMESTAMP(3) WHERE id=?", reservation);
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "inconsistent")).isInstanceOf(ApiException.class);
    }
    @Test void buyerAndSellerCanEachReviewTheOtherExactlyOnce() {
        complete();
        var buyerReview = reviews.create(actor(buyer), reservation, 5, "great");
        var sellerReview = reviews.create(actor(seller), reservation, 4, "thanks");
        assertThat(buyerReview.reviewerId()).isEqualTo(buyer); assertThat(buyerReview.revieweeId()).isEqualTo(seller);
        assertThat(sellerReview.reviewerId()).isEqualTo(seller); assertThat(sellerReview.revieweeId()).isEqualTo(buyer);
        assertThat(reviews.forReservation(actor(buyer), reservation)).hasSize(2);
        assertThat(reviews.forReservation(actor(seller), reservation)).hasSize(2);
    }
    @Test void sameNormalizedReviewRetryReturnsOriginalWithoutDuplicateEffects() {
        complete(); var first = reviews.create(actor(buyer), reservation, 5, " great ");
        var repeated = reviews.create(actor(buyer), reservation, 5, "great");
        assertThat(repeated.id()).isEqualTo(first.id()); assertThat(repeated.createdAt()).isEqualTo(first.createdAt());
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_type='REVIEW' AND business_id=?", first.id())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_type='REVIEW' AND business_id=?", first.id())).isEqualTo(1);
    }
    @Test void immutableReviewCannotBeChangedByRepeatingCreation() {
        complete(); reviews.create(actor(buyer), reservation, 5, "great");
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 1, "great")).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.REVIEW_ALREADY_EXISTS));
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "different")).isInstanceOf(ApiException.class);
        assertThat(reviews.forReservation(actor(buyer), reservation).get(0).rating()).isEqualTo(5);
    }
    @ParameterizedTest @NullSource @ValueSource(ints = {0, -1, 6, 100})
    void outOfRangeRatingsCannotCreateRecords(Integer rating) {
        complete(); assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, rating, "invalid")).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isZero();
    }
    @Test void ratingBoundsAndMaximumContentLengthAreAccepted() {
        complete(); assertThat(reviews.create(actor(buyer), reservation, 1, "x".repeat(2000)).content()).hasSize(2000);
        assertThat(reviews.create(actor(seller), reservation, 5, null).rating()).isEqualTo(5);
    }
    @Test void oversizedContentIsRejectedBeforePersistence() {
        complete(); assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "x".repeat(2001))).isInstanceOf(ApiException.class);
    }
    @Test void blankContentAndNullAreTheSameIdempotentRatingOnlyReview() {
        complete(); var row = reviews.create(actor(buyer), reservation, 5, " \t");
        assertThat(row.content()).isNull(); assertThat(reviews.create(actor(buyer), reservation, 5, null).id()).isEqualTo(row.id());
    }
    @Test void outsiderCannotReviewOrReadTransactionReviews() {
        complete(); reviews.create(actor(buyer), reservation, 5, "private review text");
        assertThatThrownBy(() -> reviews.create(actor(outsider), reservation, 5, "fake")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> reviews.forReservation(actor(outsider), reservation)).isInstanceOf(ApiException.class);
    }
    @Test void mineSeparatesSentAndReceivedAndDoesNotExposeOtherUsersHistory() {
        complete(); var sent = reviews.create(actor(buyer), reservation, 5, "great"); var received = reviews.create(actor(seller), reservation, 4, "thanks");
        assertThat(reviews.mine(actor(buyer), "SENT", 0, 20).content()).extracting(ReviewResponse::id).containsExactly(sent.id());
        assertThat(reviews.mine(actor(buyer), "RECEIVED", 0, 20).content()).extracting(ReviewResponse::id).containsExactly(received.id());
        assertThat(reviews.mine(actor(outsider), "RECEIVED", 0, 20).totalElements()).isZero();
    }
    @Test void mineValidatesDirectionAndPageBounds() {
        assertThatThrownBy(() -> reviews.mine(actor(buyer), "OTHER", 0, 20)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> reviews.mine(actor(buyer), "SENT", -1, 20)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> reviews.mine(actor(buyer), "SENT", 0, 51)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> reviews.mine(actor(buyer), "SENT", 0, 0)).isInstanceOf(ApiException.class);
    }
    @Test void mineReturnsStablePaginationMetadata() {
        complete(); reviews.create(actor(buyer), reservation, 5, "great");
        var first = reviews.mine(actor(buyer), "SENT", 0, 1); var next = reviews.mine(actor(buyer), "SENT", 1, 1);
        assertThat(first.totalElements()).isEqualTo(1); assertThat(first.totalPages()).isEqualTo(1);
        assertThat(first.content()).hasSize(1); assertThat(next.content()).isEmpty(); assertThat(next.totalElements()).isEqualTo(1);
    }
    @Test void noReviewsHasNullAverageRatherThanAFalseZeroOrFive() {
        var summary = reviews.summary(seller);
        assertThat(summary.totalCount()).isZero(); assertThat(summary.averageRating()).isNull(); assertThat(summary.fiveStarCount()).isZero();
    }
    @Test void aggregateUsesValidReviewsAndStarBreakdown() {
        complete(); reviews.create(actor(buyer), reservation, 4, "great");
        assertThat(reviews.summary(seller).totalCount()).isZero();
        reviews.create(actor(seller),reservation,5,null);
        var summary = reviews.summary(seller);
        assertThat(summary.totalCount()).isEqualTo(1); assertThat(summary.averageRating()).isEqualByComparingTo("4.00");
        assertThat(summary.fourStarCount()).isEqualTo(1); assertThat(summary.fiveStarCount()).isZero();
    }
    @Test void publicSummaryHidesInactiveAndMissingAccounts() {
        assertThatThrownBy(() -> reviews.summary(ids.nextId())).isInstanceOf(ApiException.class);
        jdbc.update("UPDATE users SET status='BANNED' WHERE id=?", seller);
        assertThatThrownBy(() -> reviews.summary(seller)).isInstanceOf(ApiException.class);
    }
    @Test void importedUncompletedReviewDoesNotInflateCredit() {
        rawReview(buyer, seller, "UTC_TIMESTAMP(3)");
        assertThat(reviews.summary(seller).totalCount()).isZero();
        assertThat(reviews.forReservation(actor(buyer), reservation)).isEmpty();
    }
    @Test void unrelatedReviewerCannotInflateCompletedTransactionCredit() {
        complete(); rawReview(outsider, seller, "UTC_TIMESTAMP(3)");
        assertThat(reviews.summary(seller).totalCount()).isZero(); assertThat(reviews.mine(actor(outsider), "SENT", 0, 20).content()).isEmpty();
    }
    @Test void unrelatedRevieweeIsExcludedAndNotSilentlyOverwritten() {
        complete(); rawReview(buyer, outsider, "UTC_TIMESTAMP(3)");
        assertThat(reviews.summary(outsider).totalCount()).isZero();
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "fake")).isInstanceOf(IllegalStateException.class);
    }
    @Test void reviewPredatingCompletionIsNotCountedAfterStatusChanges() {
        complete(); rawReview(buyer, seller, "DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 DAY)");
        assertThat(reviews.summary(seller).totalCount()).isZero(); assertThat(reviews.forReservation(actor(buyer), reservation)).isEmpty();
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "imported")).isInstanceOf(IllegalStateException.class);
    }
    @Test void sellerAndBuyerCanReviewConcurrently() throws Exception {
        complete(); race(() -> reviews.create(actor(buyer), reservation, 5, "great"), () -> reviews.create(actor(seller), reservation, 4, "thanks"));
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isEqualTo(2);
    }
    @Test void concurrentIdenticalReviewRetryCreatesOneRecord() throws Exception {
        complete(); race(() -> reviews.create(actor(buyer), reservation, 5, "great"), () -> reviews.create(actor(buyer), reservation, 5, "great"));
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isEqualTo(1);
    }
    @Test void concurrentDifferentReviewsBySameUserHaveOneWinner() throws Exception {
        complete(); var results = race(() -> reviews.create(actor(buyer), reservation, 5, "great"), () -> reviews.create(actor(buyer), reservation, 1, "poor"));
        assertThat(results.stream().filter(ReviewResponse.class::isInstance).count()).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isEqualTo(1);
    }
    @Test void reviewAuditFailureRollsBackReviewAndNotification() throws Exception {
        complete(); adminSql("CREATE TRIGGER test_t4_review_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action_type='REVIEW_CREATED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T4 review audit failure'; END IF; END");
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "great")).isInstanceOf(RuntimeException.class);
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isZero();
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE actor_id=? AND action_type='REVIEW_CREATED'", buyer)).isZero();
    }
    @Test void reviewTaskFailureRollsBackReviewAuditAndOutbox() throws Exception {
        complete(); adminSql("CREATE TRIGGER test_t4_review_task_failure BEFORE INSERT ON scheduled_tasks FOR EACH ROW BEGIN IF NEW.task_type='SEND_NOTIFICATION' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T4 review task failure'; END IF; END");
        assertThatThrownBy(() -> reviews.create(actor(buyer), reservation, 5, "great")).isInstanceOf(RuntimeException.class);
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isZero();
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE actor_id=? AND action_type='REVIEW_CREATED'", buyer)).isZero();
    }
    @Test void reviewTextDoesNotLeakThroughNotificationsOrAudit() {
        complete(); String text = "private handover details"; var row = reviews.create(actor(buyer), reservation, 5, text); runDue();
        assertThat(jdbc.queryForObject("SELECT content FROM notifications WHERE business_type='REVIEW' AND business_id=?", String.class, row.id())).doesNotContain(text);
        assertThat(jdbc.queryForObject("SELECT summary FROM audit_logs WHERE business_type='REVIEW' AND business_id=?", String.class, row.id())).doesNotContain(text);
    }
    @Test void realReviewLockTimeoutCanRetryWithoutDuplicateHistory() throws Exception {
        complete(); ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) { lock.setLong(1, product); lock.executeQuery().close(); }
            Throwable error = pool.submit(() -> catchThrowable(() -> reviews.create(actor(buyer), reservation, 5, "great"))).get(12, TimeUnit.SECONDS);
            assertThat(error).isNotNull(); Throwable root = error; while (root.getCause() != null) root = root.getCause();
            assertThat(root).isInstanceOf(SQLException.class); assertThat(((SQLException) root).getErrorCode()).isEqualTo(1205);
            assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isZero();
            blocker.rollback(); assertThat(reviews.create(actor(buyer), reservation, 5, "great").rating()).isEqualTo(5);
        } finally { pool.shutdownNow(); }
    }
    @Test void apiSummaryIsPublicButReviewBodiesRequireOwnership() throws Exception {
        complete(); reviews.create(actor(buyer), reservation, 5, "private text");
        assertThat(reviews.summary(seller).totalCount()).isZero();
        reviews.create(actor(seller),reservation,5,null);
        mvc.perform(get("/api/users/" + seller + "/review-summary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(1)).andExpect(jsonPath("$.data.fiveStarCount").value(1))
                .andExpect(jsonPath("$.data.content").doesNotExist());
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        String result = mvc.perform(get(path()).header("Authorization", token(outsider))).andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
        assertThat(result).doesNotContain("private text");
        mvc.perform(get("/api/my/reviews").header("Authorization", token(seller))).andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].content").value("private text"));
    }
    @Test void apiValidatesRatingAndDerivesReviewerAndRecipientFromJwt() throws Exception {
        complete();
        mvc.perform(post(path()).contentType("application/json").content("{\"rating\":5}")).andExpect(status().isUnauthorized());
        mvc.perform(post(path()).header("Authorization", token(buyer)).contentType("application/json").content("{\"rating\":6}")).andExpect(status().isBadRequest());
        mvc.perform(post(path()).header("Authorization", token(buyer)).contentType("application/json").content("{\"rating\":5,\"content\":\"great\",\"reviewerId\":" + outsider + ",\"revieweeId\":" + buyer + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reviewerId").value(buyer)).andExpect(jsonPath("$.data.revieweeId").value(seller));
        mvc.perform(get("/api/my/reviews?size=51").header("Authorization", token(buyer))).andExpect(status().isBadRequest());
    }
    @ParameterizedTest @ValueSource(strings = {"4.5", "\"5\"", "true", "{}"})
    void apiDoesNotCoerceFractionalOrNonnumericRating(String value) throws Exception {
        complete();
        mvc.perform(post(path()).header("Authorization", token(buyer)).contentType("application/json")
                .content("{\"rating\":" + value + "}")).andExpect(status().isBadRequest());
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?", reservation)).isZero();
    }
    @Test void reservationCreationThroughCompletionAndBothReviewsWorksTogether() {
        jdbc.update("DELETE FROM reservations WHERE id=?", reservation);
        reservation = reservationService.create(actor(buyer), product, "please reserve").summary().id();
        reservationService.accept(actor(seller), reservation, "accepted");
        complete(); reviews.create(actor(buyer), reservation, 5, "great"); reviews.create(actor(seller), reservation, 5, "thanks");
        assertThat(reservationStatus()).isEqualTo("COMPLETED"); assertThat(productStatus()).isEqualTo("SOLD");
        assertThat(reviews.forReservation(actor(buyer), reservation)).hasSize(2); assertThat(reviews.summary(seller).totalCount()).isEqualTo(1);
    }

    private String path() { return "/api/reservations/" + reservation + "/reviews"; }
    private void rawReview(long reviewer, long reviewee, String timestamp) {
        // Timestamp expression is a fixed test literal, never API input.
        jdbc.update("INSERT INTO reviews(id,reservation_id,reviewer_id,reviewee_id,rating,content,created_at,updated_at) VALUES (?,?,?,?,5,'imported'," + timestamp + "," + timestamp + ")",
                ids.nextId(), reservation, reviewer, reviewee);
    }
}

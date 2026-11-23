package com.neighbortrade.module.reservation;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.sql.*;
import java.util.Set;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CompletionIntegrationTest extends CompletedTradeFixture {
    @Test void statusExplainsMissingAgreementWithoutCreatingReceipts() {
        var status = completions.status(actor(buyer), reservation);
        assertThat(status.canConfirm()).isFalse(); assertThat(status.blockReason()).isEqualTo("NO_CONFIRMED_ARRANGEMENT");
        assertThat(status.confirmationContext()).isNull(); assertThat(receiptCount()).isZero();
    }
    @Test void agreementConsentDoesNotCountAsPhysicalCompletion() {
        arrange(); var status = completions.status(actor(buyer), reservation);
        assertThat(status.canConfirm()).isTrue(); assertThat(status.buyerConfirmedAt()).isNull(); assertThat(status.sellerConfirmedAt()).isNull();
        assertThat(receiptCount()).isZero(); assertOccupied();
    }
    @Test void firstPartyLeavesReservationAcceptedAndProductOccupied() {
        arrange(); var status = completions.confirm(actor(buyer), reservation, context());
        assertThat(status.buyerConfirmedAt()).isNotNull(); assertThat(status.sellerConfirmedAt()).isNull();
        assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertThat(productStatus()).isEqualTo("LISTED"); assertOccupied();
        assertThat(receiptCount()).isEqualTo(1);
    }
    @Test void sellerCanConfirmFirstAndBuyerCompletes() {
        arrange(); String context = context(); completions.confirm(actor(seller), reservation, context);
        var status = completions.confirm(actor(buyer), reservation, context);
        assertThat(status.reservationStatus()).isEqualTo("COMPLETED"); assertThat(status.productStatus()).isEqualTo("SOLD");
        assertThat(status.completedAt()).isNotNull(); assertThat(status.blockReason()).isEqualTo("ALREADY_COMPLETED");
        assertThat(jdbc.queryForObject("SELECT active_product_id FROM reservations WHERE id=?", Long.class, reservation)).isNull();
    }
    @Test void bothPartiesCompleteAtomicallyAndCannotReuseSoldProduct() {
        complete();
        assertThat(reservationStatus()).isEqualTo("COMPLETED"); assertThat(productStatus()).isEqualTo("SOLD");
        assertThat(receiptCount()).isEqualTo(2);
        assertThatThrownBy(() -> reservationService.create(actor(outsider), product, "reserve sold item")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> agreements.create(actor(buyer), reservation, proposal(1, "point", "new notes"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> cancellations.create(actor(seller), reservation, "cancel completed")).isInstanceOf(ApiException.class);
    }
    @Test void repeatedConfirmationDoesNotDuplicateReceiptsOrNotifications() {
        arrange(); String context = context();
        var first = completions.confirm(actor(buyer), reservation, context);
        var repeated = completions.confirm(actor(buyer), reservation, context);
        assertThat(repeated.buyerConfirmedAt()).isEqualTo(first.buyerConfirmedAt());
        completions.confirm(actor(seller), reservation, context);
        completions.confirm(actor(seller), reservation, context); completions.confirm(actor(buyer), reservation, context);
        assertThat(receiptCount()).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_id=? AND action_type='RESERVATION_COMPLETED'", reservation)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='RESERVATION_COMPLETED'", reservation)).isEqualTo(2);
    }
    @Test void staleOrForgedContextCannotConfirmANewerAgreement() {
        arrange(); String old = context(); agreements.create(actor(buyer), reservation, proposal(1, "point", "new notes"));
        assertThat(context()).isNotEqualTo(old);
        assertThatThrownBy(() -> completions.confirm(actor(buyer), reservation, old)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COMPLETION_CONTEXT_CONFLICT));
        assertThatThrownBy(() -> completions.confirm(actor(buyer), reservation, "' OR 1=1 --")).isInstanceOf(ApiException.class);
        assertThat(receiptCount()).isZero();
    }
    @Test void notesVersionChangeRequiresFreshCompletionButKeepsOldReceiptHistory() {
        arrange(); completions.confirm(actor(buyer), reservation, context());
        agreements.create(actor(seller), reservation, proposal(1, "point", "new notes"));
        var status = completions.status(actor(seller), reservation);
        assertThat(status.buyerConfirmedAt()).isNull(); assertThat(receiptCount()).isEqualTo(1);
        completions.confirm(actor(seller), reservation, context()); assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        completions.confirm(actor(buyer), reservation, context()); assertThat(reservationStatus()).isEqualTo("COMPLETED");
        assertThat(receiptCount()).isEqualTo(3);
    }
    @Test void outstandingProposalBlocksCompletionEvenThoughOldAgreementRemainsEffective() {
        arrange(); agreements.create(actor(buyer), reservation, proposal(1, "new point", "notes"));
        var status = completions.status(actor(seller), reservation);
        assertThat(status.blockReason()).isEqualTo("TRADE_PROPOSAL_PENDING");
        assertThatThrownBy(() -> completions.confirm(actor(seller), reservation, context())).isInstanceOf(ApiException.class);
    }
    @Test void proposalThenRejectionInvalidatesPriorCompletionContext() {
        arrange(); String old = context(); completions.confirm(actor(buyer), reservation, old);
        var proposal = agreements.create(actor(seller), reservation, proposal(1, "new point", "notes"));
        agreements.reject(actor(buyer), proposal.id(), "keep original");
        assertThat(context()).isNotEqualTo(old);
        assertThat(completions.status(actor(buyer), reservation).buyerConfirmedAt()).isNull();
        assertThatThrownBy(() -> completions.confirm(actor(seller), reservation, old)).isInstanceOf(ApiException.class);
    }
    @Test void cancellationCycleInvalidatesOldCompletionAndPreservesAuditHistory() {
        arrange(); String old = context(); completions.confirm(actor(buyer), reservation, old);
        long cancellation = cancellations.create(actor(seller), reservation, "consider cancel").id();
        assertThatThrownBy(() -> completions.confirm(actor(seller), reservation, context())).isInstanceOf(ApiException.class);
        cancellations.resolve(actor(buyer), cancellation, "REJECTED", null);
        assertThat(context()).isNotEqualTo(old);
        assertThat(completions.status(actor(buyer), reservation).buyerConfirmedAt()).isNull(); assertThat(receiptCount()).isEqualTo(1);
        completions.confirm(actor(seller), reservation, context()); assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        completions.confirm(actor(buyer), reservation, context()); assertThat(reservationStatus()).isEqualTo("COMPLETED");
    }
    @ParameterizedTest @ValueSource(strings = {"PENDING", "CANCEL_PENDING", "PLATFORM_REVIEW"})
    void nonAcceptedReservationsCannotComplete(String state) {
        arrange(); jdbc.update("UPDATE reservations SET status=? WHERE id=?", state, reservation);
        assertThat(completions.status(actor(buyer), reservation).canConfirm()).isFalse();
        assertThatThrownBy(() -> completions.confirm(actor(buyer), reservation, context())).isInstanceOf(ApiException.class);
        assertThat(receiptCount()).isZero(); assertThat(productStatus()).isEqualTo("LISTED");
    }
    @Test void outsiderAndAdministratorRoleDoNotAuthorizeCompletion() throws Exception {
        arrange(); String context = context();
        assertThatThrownBy(() -> completions.status(actor(outsider), reservation)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> completions.confirm(actor(outsider), reservation, context)).isInstanceOf(ApiException.class);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,3)", outsider);
        mvc.perform(get(path()).header("Authorization", token(outsider))).andExpect(status().isForbidden());
        assertThat(receiptCount()).isZero();
    }
    @Test void malformedLegacyAuditDoesNotBecomeACompletionReceipt() {
        arrange();
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary)
                VALUES (?,'USER',?,'RESERVATION_COMPLETION_CONFIRMED','RESERVATION',?,'legacy-unversioned receipt')
                """, ids.nextId(), buyer, reservation);
        completions.confirm(actor(seller), reservation, context());
        assertThat(completions.status(actor(buyer), reservation).buyerConfirmedAt()).isNull();
        assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        completions.confirm(actor(buyer), reservation, context()); assertThat(reservationStatus()).isEqualTo("COMPLETED");
    }
    @Test void unrelatedActorsCannotBeCountedAsTheOtherParty() {
        arrange();
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary)
                VALUES (?,'USER',?,'RESERVATION_COMPLETION_CONFIRMED','RESERVATION',?,JSON_OBJECT('schemaVersion',1,'context',?))
                """, ids.nextId(), outsider, reservation, context());
        completions.confirm(actor(buyer), reservation, context());
        assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertThat(completions.status(actor(buyer), reservation).sellerConfirmedAt()).isNull();
    }
    @Test void failureMarkingSoldRollsBackReservationSecondReceiptAndCompletionNotification() throws Exception {
        arrange(); String context = context(); completions.confirm(actor(buyer), reservation, context);
        adminSql("CREATE TRIGGER test_t4_sale_failure BEFORE UPDATE ON products FOR EACH ROW BEGIN IF NEW.listing_status='SOLD' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T4 sale failure'; END IF; END");
        assertThatThrownBy(() -> completions.confirm(actor(seller), reservation, context)).isInstanceOf(RuntimeException.class);
        assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertThat(productStatus()).isEqualTo("LISTED"); assertOccupied();
        assertThat(receiptCount()).isEqualTo(1); assertThat(completions.status(actor(buyer), reservation).sellerConfirmedAt()).isNull();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='RESERVATION_COMPLETED'", reservation)).isZero();
    }
    @Test void completionAuditFailureRollsBackBothLifecycleChanges() throws Exception {
        arrange(); String context = context(); completions.confirm(actor(buyer), reservation, context);
        adminSql("CREATE TRIGGER test_t4_completion_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action_type='RESERVATION_COMPLETED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T4 completion audit failure'; END IF; END");
        assertThatThrownBy(() -> completions.confirm(actor(seller), reservation, context)).isInstanceOf(RuntimeException.class);
        assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertThat(productStatus()).isEqualTo("LISTED"); assertThat(receiptCount()).isEqualTo(1);
    }
    @Test void firstReceiptFailureDoesNotLeaveNotificationOrConfirmation() throws Exception {
        arrange(); adminSql("CREATE TRIGGER test_t4_receipt_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action_type='RESERVATION_COMPLETION_CONFIRMED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T4 receipt failure'; END IF; END");
        assertThatThrownBy(() -> completions.confirm(actor(buyer), reservation, context())).isInstanceOf(RuntimeException.class);
        assertThat(receiptCount()).isZero(); assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='RESERVATION_COMPLETION_REQUESTED'", reservation)).isZero();
    }
    @Test void completionOutboxFailureRollsBackSoldAndCompleted() throws Exception {
        arrange(); String context = context(); completions.confirm(actor(buyer), reservation, context);
        adminSql("CREATE TRIGGER test_t4_outbox_failure BEFORE INSERT ON notifications FOR EACH ROW BEGIN IF NEW.notification_type='RESERVATION_COMPLETED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T4 completion outbox failure'; END IF; END");
        assertThatThrownBy(() -> completions.confirm(actor(seller), reservation, context)).isInstanceOf(RuntimeException.class);
        assertThat(productStatus()).isEqualTo("LISTED"); assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertThat(receiptCount()).isEqualTo(1);
    }
    @Test void simultaneousConfirmationsProduceOneCompletedTransaction() throws Exception {
        arrange(); String context = context(); race(() -> completions.confirm(actor(buyer), reservation, context), () -> completions.confirm(actor(seller), reservation, context));
        assertThat(reservationStatus()).isEqualTo("COMPLETED"); assertThat(productStatus()).isEqualTo("SOLD"); assertThat(receiptCount()).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_id=? AND action_type='RESERVATION_COMPLETED'", reservation)).isEqualTo(1);
    }
    @Test void simultaneousSamePartyConfirmationsCommitOneReceipt() throws Exception {
        arrange(); String context = context(); race(() -> completions.confirm(actor(buyer), reservation, context), () -> completions.confirm(actor(buyer), reservation, context));
        assertThat(receiptCount()).isEqualTo(1); assertThat(reservationStatus()).isEqualTo("ACCEPTED");
    }
    @Test void completionRacingWithCancellationHasNoHalfSoldOutcome() throws Exception {
        arrange(); String context = context(); completions.confirm(actor(buyer), reservation, context);
        race(() -> completions.confirm(actor(seller), reservation, context), () -> cancellations.create(actor(buyer), reservation, "cancel"));
        String state = reservationStatus(); assertThat(state).isIn("COMPLETED", "CANCEL_PENDING");
        assertThat(productStatus()).isEqualTo(state.equals("COMPLETED") ? "SOLD" : "LISTED");
        if (state.equals("CANCEL_PENDING")) assertOccupied();
    }
    @Test void completionRacingWithNewProposalCannotUseStaleReceipt() throws Exception {
        arrange(); String context = context(); completions.confirm(actor(buyer), reservation, context);
        race(() -> completions.confirm(actor(seller), reservation, context), () -> agreements.create(actor(buyer), reservation, proposal(1, "new point", "notes")));
        if (reservationStatus().equals("COMPLETED")) assertThat(productStatus()).isEqualTo("SOLD");
        else {
            assertThat(productStatus()).isEqualTo("LISTED"); assertThat(completions.status(actor(buyer), reservation).canConfirm()).isFalse();
            assertThat(completions.status(actor(buyer), reservation).blockReason()).isEqualTo("TRADE_PROPOSAL_PENDING");
        }
    }
    @Test void realLockTimeout1205LeavesNoReceiptAndCanRetryAfterRelease() throws Exception {
        arrange(); String context = context(); ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) { lock.setLong(1, product); lock.executeQuery().close(); }
            Throwable error = pool.submit(() -> catchThrowable(() -> completions.confirm(actor(buyer), reservation, context))).get(12, TimeUnit.SECONDS);
            assertThat(error).isNotNull(); Throwable root = error; while (root.getCause() != null) root = root.getCause();
            assertThat(root).isInstanceOf(SQLException.class); assertThat(((SQLException) root).getErrorCode()).isEqualTo(1205); assertThat(receiptCount()).isZero();
            blocker.rollback(); assertThat(completions.confirm(actor(buyer), reservation, context).buyerConfirmedAt()).isNotNull();
        } finally { pool.shutdownNow(); }
    }
    @Test void apiRequiresAuthenticationContextAndParticipantOwnership() throws Exception {
        arrange(); String context = context();
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        mvc.perform(get(path()).header("Authorization", token(buyer))).andExpect(status().isOk()).andExpect(jsonPath("$.data.canConfirm").value(true));
        mvc.perform(post(path()).header("Authorization", token(buyer)).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(post(path()).header("Authorization", token(outsider)).contentType("application/json").content("{\"expectedContext\":\"" + context + "\"}")).andExpect(status().isForbidden());
        mvc.perform(post(path()).header("Authorization", token(buyer)).contentType("application/json").content("{\"expectedContext\":\"" + context + "\",\"actorId\":" + seller + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reservationStatus").value("ACCEPTED"));
        assertThat(completions.status(actor(buyer), reservation).sellerConfirmedAt()).isNull();
    }
    private String path() { return "/api/reservations/" + reservation + "/completion-confirmations"; }
}

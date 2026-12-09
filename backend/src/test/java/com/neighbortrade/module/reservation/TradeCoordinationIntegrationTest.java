package com.neighbortrade.module.reservation;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.dispute.service.GovernanceCaseService;
import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.module.reservation.dto.ReservationDetailResponse;
import com.neighbortrade.module.reservation.dto.TradeArrangementResponse;
import com.neighbortrade.module.reservation.service.HandoverService;
import com.neighbortrade.module.reservation.service.WaitlistService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TradeCoordinationIntegrationTest extends CompletedTradeFixture {
    @Autowired WaitlistService waitlist;
    @Autowired HandoverService handovers;
    @Autowired GovernanceCaseService cases;

    @Test
    void ordinaryBuyersCannotJumpTheWaitlistAndClaimsAreIdempotent() throws Exception {
        long first = waitlist.join(actor(outsider), product);
        long other = user();
        long second = waitlist.join(actor(other), product);
        assertThat(waitStatus(first)).isEqualTo("WAITING");
        releaseBase();

        var outcomes = race(() -> reservationService.create(actor(other),product,"Try to jump"),
                () -> { waitlist.join(actor(outsider),product); return waitStatus(first); });

        assertThat(outcomes).anySatisfy(value -> assertThat(value).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.WAITLIST_PRIORITY)));
        assertThat(waitStatus(first)).isEqualTo("OFFERED");
        assertThat(waitStatus(second)).isEqualTo("WAITING");
        var created = reservationService.claimWaitlist(actor(outsider),first);
        assertThat(reservationService.claimWaitlist(actor(outsider),first).summary().id()).isEqualTo(created.summary().id());
        assertThat(waitStatus(first)).isEqualTo("CLAIMED");
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE active_product_id=?",product)).isEqualTo(1);
    }

    @Test
    void lateClaimAndExpiryCannotCreateAReservationForTheOldHolder() throws Exception {
        long first = waitlist.join(actor(outsider),product);
        long other = user();
        long second = waitlist.join(actor(other),product);
        releaseBase();
        waitlist.join(actor(outsider),product);
        jdbc.update("UPDATE reservation_waitlist SET offered_until=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 SECOND) WHERE id=?",first);
        race(() -> reservationService.claimWaitlist(actor(outsider),first),
                () -> { waitlist.advanceDueOffers(); return waitStatus(second); });
        assertThat(waitStatus(first)).isEqualTo("EXPIRED");
        assertThat(waitStatus(second)).isEqualTo("OFFERED");
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE active_product_id=?",product)).isZero();
        reservationService.claimWaitlist(actor(other),second);
        assertThat(waitStatus(second)).isEqualTo("CLAIMED");
    }

    @Test
    void bundleRacingWithASingleReservationEitherOccupiesBothOrCreatesNeither() throws Exception {
        long first = item(seller);
        long second = item(seller);
        var result = race(() -> reservationService.createBundle(actor(buyer),List.of(first,second),"Bundle",UUID.randomUUID()),
                () -> reservationService.create(actor(outsider),second,"Single"));
        assertThat(result.stream().filter(ReservationDetailResponse.class::isInstance).count()).isEqualTo(1);
        int activeFirst = count("SELECT COUNT(*) FROM reservations WHERE active_product_id=?", first);
        int bundleLegs = count("SELECT COUNT(*) FROM reservation_bundle_items i JOIN reservations r ON r.id=i.reservation_id WHERE r.product_id=?", second);
        assertThat(activeFirst).isEqualTo(bundleLegs);
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE active_product_id=?",second)).isEqualTo(1);
    }

    @Test
    void bundleRetryReturnsTheSamePrimaryAndCompletionSellsEveryLeg() {
        long first = item(seller);
        long second = item(seller);
        var key = UUID.randomUUID();
        long primary = reservationService.createBundle(actor(buyer),List.of(first,second),"Bundle",key).summary().id();
        assertThat(reservationService.createBundle(actor(buyer),List.of(second,first),"Bundle",key).summary().id()).isEqualTo(primary);
        long partner = jdbc.queryForObject("SELECT reservation_id FROM reservation_bundle_items WHERE bundle_id=? AND reservation_id<>?",
                Long.class,primary,primary);
        assertThatThrownBy(() -> reservationService.accept(actor(seller),partner,null)).isInstanceOf(ApiException.class);
        reservationService.accept(actor(seller),primary,null);
        assertThat(count("SELECT COUNT(*) FROM reservation_bundle_items i JOIN reservations r ON r.id=i.reservation_id WHERE i.bundle_id=? AND r.status='ACCEPTED'",primary)).isEqualTo(2);
        long arrangement = propose(primary,0,Instant.parse("2028-01-10T03:00:00Z")).id();
        agreements.confirm(actor(buyer),arrangement);
        agreements.confirm(actor(seller),arrangement);
        String context = completions.status(actor(buyer),primary).confirmationContext();
        completions.confirm(actor(buyer),primary,context);
        completions.confirm(actor(seller),primary,context);
        assertThat(count("SELECT COUNT(*) FROM reservation_bundle_items i JOIN reservations r ON r.id=i.reservation_id JOIN products p ON p.id=r.product_id WHERE i.bundle_id=? AND r.status='COMPLETED' AND p.listing_status='SOLD'",primary)).isEqualTo(2);
    }

    @Test
    void simultaneousOverlappingConfirmationsHaveOnlyOneWinnerAndBackToBackIsAllowed() throws Exception {
        long over = acceptedItem(outsider);
        var start = Instant.parse("2028-01-10T03:00:00Z");
        long one = propose(reservation,0,start).id();
        long two = propose(over,0,start.plusSeconds(600)).id();
        agreements.confirm(actor(seller),one);
        agreements.confirm(actor(outsider),two);
        var result = race(() -> agreements.confirm(actor(buyer),one),() -> agreements.confirm(actor(buyer),two));
        assertThat(result.stream().filter(TradeArrangementResponse.class::isInstance).count()).isEqualTo(1);
        assertThat(result).anySatisfy(value -> assertThat(value).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.HANDOVER_TIME_CONFLICT)));
        long available = acceptedItem(outsider);
        var confirmed = handovers.schedule(buyer).get(0);
        Instant end = com.neighbortrade.module.reservation.repository.ExchangeRepository.time(confirmed,"handover_end_at").toInstant(java.time.ZoneOffset.UTC);
        long adjacent = propose(available,0,end).id();
        agreements.confirm(actor(outsider),adjacent);
        assertThat(agreements.confirm(actor(buyer),adjacent).status()).isEqualTo("CONFIRMED");
    }

    @Test
    void checkInRetryAndHandoverReviewNeverReleaseOrDecideAReservation() throws Exception {
        long slot = propose(reservation,0,Instant.now().minusSeconds(60)).id();
        agreements.confirm(actor(seller),slot);
        agreements.confirm(actor(buyer),slot);
        var duplicate = race(() -> handovers.record(actor(buyer),reservation,slot,"CHECK_IN",null),
                () -> handovers.record(actor(buyer),reservation,slot,"CHECK_IN",null));
        assertThat(duplicate.get(0)).isEqualTo(duplicate.get(1));
        jdbc.update("UPDATE trade_arrangements SET handover_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 35 MINUTE),handover_end_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 5 MINUTE) WHERE id=?",slot);
        long report = handovers.record(actor(seller),reservation,slot,"NO_SHOW","I did not meet the other party");
        long dispute = cases.open(actor(seller),reservation,"Handover","Please review the records");
        var admin = admin();
        cases.reviewHandover(admin,dispute,report,0,"INSUFFICIENT","A check-in alone does not establish what happened");
        assertThat(count("SELECT COUNT(*) FROM trade_handover_events WHERE arrangement_id=?",slot)).isEqualTo(3);
        assertThatThrownBy(() -> cases.reviewHandover(admin,dispute,report,0,"SUPPORTED","Duplicate")).isInstanceOf(ApiException.class);
        assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW");
        assertOccupied();
        assertThat(count("SELECT COUNT(*) FROM case_decisions WHERE dispute_case_id=?",dispute)).isZero();
    }

    @Test
    void concurrentCaseClaimsHaveOneWinnerAndTransferRejectsStaleWrites() throws Exception {
        long dispute = cases.open(actor(buyer),reservation,"Claim","Assignment and transfer");
        var first = admin();
        var second = admin();
        var outcomes = race(() -> cases.assign(first,dispute,0,null,"Claim"),() -> cases.assign(second,dispute,0,null,"Claim"));
        assertThat(outcomes.stream().filter(Integer.class::isInstance).count()).isEqualTo(1);
        long winner = jdbc.queryForObject("SELECT assigned_auditor_id FROM dispute_cases WHERE id=?",Long.class,dispute);
        var previous = first.id()==winner ? first : second;
        var next = first.id()==winner ? second : first;
        assertThat(cases.assign(previous,dispute,1,next.id(),"Handover")).isEqualTo(2);
        assertThatThrownBy(() -> cases.contact(previous,dispute,buyer,"IN_APP","REACHED","Stale",
                java.time.LocalDateTime.now(java.time.ZoneOffset.UTC),1)).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM case_contact_records WHERE dispute_case_id=?",dispute)).isZero();
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_type='DISPUTE_CASE' AND business_id=? AND action_type IN ('CASE_CLAIMED','CASE_TRANSFERRED')",dispute)).isEqualTo(2);
    }

    @Test
    void endpointsRequireTheCorrectAccountAndKeepAWithdrawnOfferOutOfTheQueue() throws Exception {
        String auth = token(outsider);
        mvc.perform(get("/api/my/waitlist")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/products/"+product+"/waitlist").header("Authorization",token(seller)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/products/"+product+"/waitlist").header("Authorization",auth)).andExpect(status().isOk());
        long entry = jdbc.queryForObject("SELECT id FROM reservation_waitlist WHERE product_id=? AND buyer_id=?",Long.class,product,outsider);
        mvc.perform(get("/api/my/waitlist").header("Authorization",auth)).andExpect(status().isOk());
        mvc.perform(get("/api/my/handover-schedule").header("Authorization",auth)).andExpect(status().isOk());
        mvc.perform(post("/api/my/waitlist/"+entry+"/claim").header("Authorization",token(buyer))).andExpect(status().isNotFound());
        mvc.perform(post("/api/my/waitlist/"+entry+"/withdraw").header("Authorization",auth)).andExpect(status().isOk());
        waitlist.advanceDueOffers();
        assertThat(waitStatus(entry)).isEqualTo("WITHDRAWN");
        mvc.perform(get("/api/reservations/"+reservation+"/handover-events").header("Authorization",auth)).andExpect(status().isForbidden());
        mvc.perform(post("/api/reservation-bundles").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productIds\":[]}")).andExpect(status().isBadRequest());
    }

    @Test
    void invalidScheduleAndStaleHandoverCannotRecordAFact() {
        var start = Instant.parse("2028-01-10T03:00:00Z");
        assertThatThrownBy(() -> agreements.create(actor(buyer),reservation,
                new CreateTradeArrangementRequest(0,"IN_PERSON",start,"Point",null,null,null,null,start.minusSeconds(1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> agreements.create(actor(buyer),reservation,
                new CreateTradeArrangementRequest(0,"MAIL",start,null,"Address",null,null,null,start.plusSeconds(3600))))
                .isInstanceOf(IllegalArgumentException.class);
        long slot = propose(reservation,0,start).id();
        agreements.confirm(actor(buyer),slot);
        agreements.confirm(actor(seller),slot);
        assertThatThrownBy(() -> handovers.record(actor(outsider),reservation,slot,"CHECK_IN",null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> handovers.record(actor(buyer),reservation,slot+1,"CHECK_IN",null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> handovers.record(actor(buyer),reservation,slot,"CHECK_IN",null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> handovers.record(actor(seller),reservation,slot,"NO_SHOW","Too early")).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM trade_handover_events WHERE arrangement_id=?",slot)).isZero();
    }

    @Test
    void withdrawalAfterDeadlinePreservesExpiryAndAdvancesOnce() {
        long first = waitlist.join(actor(outsider), product);
        long second = waitlist.join(actor(user()), product);
        releaseBase();
        waitlist.advanceDueOffers();
        assertThat(waitStatus(first)).isEqualTo("OFFERED");
        jdbc.update("UPDATE reservation_waitlist SET offered_until=UTC_TIMESTAMP(3) WHERE id=?", first);
        waitlist.withdraw(outsider, first);
        waitlist.withdraw(outsider, first);
        assertThat(waitStatus(first)).isEqualTo("EXPIRED");
        assertThat(waitStatus(second)).isEqualTo("OFFERED");
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE active_product_id=?", product)).isZero();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_type='PRODUCT' AND business_id=? AND notification_type='WAITLIST_OFFERED'", product)).isEqualTo(2);
    }

    @Test
    void oldestLiveOfferStaysVisibleAheadOfMoreThanOnePageOfHistory() {
        long offer = waitlist.join(actor(outsider), item(seller));
        for (int i = 0; i < 21; i++) {
            long waiting = waitlist.join(actor(outsider), product);
            waitlist.withdraw(outsider, waiting);
        }
        long active = waitlist.join(actor(outsider), product);
        var firstPage = waitlist.mine(outsider, 0);
        assertThat(firstPage).hasSize(20);
        assertThat(firstPage.get(0).get("id").toString()).isEqualTo(Long.toString(offer));
        assertThat(firstPage.get(0).get("status")).isEqualTo("OFFERED");
        assertThat(firstPage.get(1).get("id").toString()).isEqualTo(Long.toString(active));
        assertThat(firstPage.get(1).get("status")).isEqualTo("WAITING");
        assertThat(waitlist.mine(outsider, 1)).hasSize(3);
        assertThat(waitlist.mine(buyer, 0)).isEmpty();
    }

    private long item(long owner) {
        long item = ids.nextId();
        jdbc.update("""
                INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                province_code,city_code,district_code,location_text,audit_status,listing_status)
                VALUES (?,?,?,'Coordination fixture','Group item',20,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED')
                """, item,owner,category);
        return item;
    }

    private long acceptedItem(long owner) {
        long id = reservationService.create(actor(buyer),item(owner),null).summary().id();
        reservationService.accept(actor(owner),id,null);
        return id;
    }

    private TradeArrangementResponse propose(long trade, int version, Instant start) {
        return agreements.create(actor(buyer),trade,
                new CreateTradeArrangementRequest(version,"IN_PERSON",start,"Point",null,null,null,null,start.plusSeconds(1800)));
    }

    private AuthenticatedUser admin() {
        long id = user();
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE role_code='ADMIN'",id);
        return new AuthenticatedUser(id,"admin","Admin",Set.of("USER","ADMIN"));
    }

    private String waitStatus(long entry) {
        return jdbc.queryForObject("SELECT status FROM reservation_waitlist WHERE id=?",String.class,entry);
    }

    private void releaseBase() {
        jdbc.update("UPDATE reservations SET status='CANCELLED',closed_at=UTC_TIMESTAMP(3),close_reason='Test release' WHERE id=?",reservation);
    }

    @AfterEach
    void cleanupCoordination() {
        for (long item : jdbc.queryForList("SELECT id FROM products WHERE category_id=?",Long.class,category)) {
            cleanNotices("PRODUCT",item);
            jdbc.update("DELETE FROM reservation_waitlist WHERE product_id=?",item);
            for (long trade : jdbc.queryForList("SELECT id FROM reservations WHERE product_id=?",Long.class,item)) {
                for (var agreement : arrangementRows.history(trade)) {
                    jdbc.update("DELETE FROM trade_handover_events WHERE arrangement_id=? AND event_type='REVIEW'",agreement.id());
                    jdbc.update("DELETE FROM trade_handover_events WHERE arrangement_id=?",agreement.id());
                    cleanNotices("TRADE_ARRANGEMENT",agreement.id());
                    jdbc.update("DELETE FROM audit_logs WHERE business_type='TRADE_ARRANGEMENT' AND business_id=?",agreement.id());
                }
                if (trade==reservation) continue;
                jdbc.update("DELETE FROM reservation_bundle_items WHERE bundle_id=? OR reservation_id=?",trade,trade);
                jdbc.update("DELETE FROM reservation_bundles WHERE id=?",trade);
                cleanNotices("RESERVATION",trade);
                jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='RESERVATION' AND business_id=?",trade);
                jdbc.update("DELETE FROM trade_arrangements WHERE reservation_id=?",trade);
                jdbc.update("DELETE FROM audit_logs WHERE business_type='RESERVATION' AND business_id=?",trade);
                jdbc.update("DELETE FROM reservation_snapshots WHERE reservation_id=?",trade);
                jdbc.update("DELETE FROM reservations WHERE id=?",trade);
            }
            if (item!=product) jdbc.update("DELETE FROM products WHERE id=?",item);
        }
    }
}

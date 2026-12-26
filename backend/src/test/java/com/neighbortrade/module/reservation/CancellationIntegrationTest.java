package com.neighbortrade.module.reservation;

import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.*;
import com.neighbortrade.module.reservation.repository.CancellationRepository;
import com.neighbortrade.module.reservation.service.CancellationService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.security.jwt.JwtService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MySQL tests. Test records alone are removed; no production database or schema is reset. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class CancellationIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired CancellationService service;
    @Autowired CancellationRepository repository;
    @Autowired NotificationService notifications;
    @Autowired ScheduledTaskRepository tasks;
    @Autowired ScheduledTaskExecutor executor;
    @Autowired ScheduledTaskFailureService failures;
    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    long buyer,seller,outsider,category,product,reservation;
    final List<Long> users=new ArrayList<>();

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET SESSION innodb_lock_wait_timeout=1, time_zone='+00:00'");
    }

    @BeforeEach void setup() {
        buyer=user(); seller=user(); outsider=user(); category=ids.nextId(); product=ids.nextId(); reservation=ids.nextId();
        jdbc.update("INSERT INTO categories(id,category_code,name,is_active) VALUES (?,?,?,1)",category,"c2_"+category,"C2 test");
        jdbc.update("""
                INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                province_code,city_code,district_code,location_text,audit_status,listing_status)
                VALUES (?,?,?,'C2 product','C2 test description',20,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED')
                """,product,seller,category);
        jdbc.update("""
                INSERT INTO reservations(id,product_id,buyer_id,seller_id,status,respond_by_at,accepted_at)
                VALUES (?,?,?,?,'ACCEPTED',DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 24 HOUR),UTC_TIMESTAMP(3))
                """,reservation,product,buyer,seller);
    }

    @AfterEach void cleanup() throws Exception {
        com.neighbortrade.support.GovernanceFixtureCleanup.casesForReservation(jdbc,reservation);
        trigger(false);
        adminSql("DROP TRIGGER IF EXISTS test_c2_deadline_failure", "DROP TRIGGER IF EXISTS test_c2_audit_failure", "DROP TRIGGER IF EXISTS test_c2_business_audit_failure");
        List<Long> requests=jdbc.queryForList("SELECT id FROM cancellation_requests WHERE reservation_id=?",Long.class,reservation);
        for (long request:requests) {
            List<Long> notices=jdbc.queryForList("SELECT id FROM notifications WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",Long.class,request);
            jdbc.update("DELETE FROM case_deadlines WHERE case_type='CANCELLATION_REQUEST' AND case_id=?",request);
            jdbc.update("UPDATE cancellation_requests SET notice_notification_id=NULL WHERE id=?",request);
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",request);
            jdbc.update("DELETE FROM cancellation_requests WHERE id=?",request);
            for (long notice:notices) {
                jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='NOTIFICATION' AND business_id=?",notice);
                jdbc.update("DELETE FROM notification_delivery_attempts WHERE notification_id=?",notice);
                jdbc.update("DELETE FROM audit_logs WHERE business_type='NOTIFICATION' AND business_id=?",notice);
                jdbc.update("DELETE FROM notifications WHERE id=?",notice);
            }
            jdbc.update("DELETE FROM audit_logs WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",request);
        }
        jdbc.update("DELETE FROM reservations WHERE id=?",reservation);
        jdbc.update("DELETE FROM products WHERE id=?",product);
        jdbc.update("DELETE FROM categories WHERE id=?",category);
        for (long user:users) {
            jdbc.update("DELETE FROM audit_logs WHERE actor_id=?",user);
            jdbc.update("DELETE FROM user_roles WHERE user_id=?",user);
            jdbc.update("DELETE FROM account_sessions WHERE user_id=?",user);
            jdbc.update("DELETE FROM users WHERE id=?",user);
        }
        users.clear();
    }

    @Test void createKeepsOccupancyAndDoesNotStartDeadlineBeforeDelivery() {
        long request=create();
        assertThat(reservationStatus()).isEqualTo("CANCEL_PENDING");
        assertOccupied();
        assertThat(repository.deadline(request,false)).isEmpty();
        assertThat(repository.find(request).orElseThrow().noticeNotificationId()).isNull();
    }
    @Test void sellerMayInitiateAndBuyerMayApprove() {
        long request=service.create(actor(seller),reservation,"seller cannot attend").id();
        service.resolve(actor(buyer),request,"APPROVED",null);
        assertThat(reservationStatus()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT active_product_id FROM reservations WHERE id=?",Long.class,reservation)).isNull();
    }
    @Test void pendingReservationCannotUseNegotiatedCancellation() {
        jdbc.update("UPDATE reservations SET status='PENDING' WHERE id=?",reservation);
        assertThatThrownBy(this::create).isInstanceOf(ApiException.class);
    }
    @Test void reasonMustNotBeBlank() { assertThatThrownBy(() -> service.create(actor(buyer),reservation," ")).isInstanceOf(ApiException.class); }
    @Test void reasonLengthIsValidatedByService() { assertThatThrownBy(() -> service.create(actor(buyer),reservation,"x".repeat(1001))).isInstanceOf(ApiException.class); }
    @Test void outsiderCannotCreateReadOrResolve() {
        assertThatThrownBy(() -> service.create(actor(outsider),reservation,"reason")).isInstanceOf(ApiException.class);
        long request=create();
        assertThatThrownBy(() -> service.detail(actor(outsider),request)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.resolve(actor(outsider),request,"APPROVED",null)).isInstanceOf(ApiException.class);
    }
    @Test void requesterCannotApproveOwnRequestAndResponderCannotWithdraw() {
        long request=create();
        assertThatThrownBy(() -> service.resolve(actor(buyer),request,"APPROVED",null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.resolve(actor(seller),request,"WITHDRAWN",null)).isInstanceOf(ApiException.class);
    }
    @Test void secondPendingRequestIsRejected() {
        create();
        assertThatThrownBy(() -> service.create(actor(seller),reservation,"second")).isInstanceOf(ApiException.class);
        assertThat(repository.ids(reservation)).hasSize(1);
    }
    @Test void deliveryAtomicallyStartsExactly48HoursAndThreeTasks() {
        long request=create(); deliverOriginal();
        var deadline=repository.deadline(request,false).orElseThrow();
        assertThat(deadline.deadlineAt()).isEqualTo(deadline.startedAt().plusHours(48));
        assertThat(service.detail(actor(buyer),request).noticeSentAt()).isEqualTo(deadline.startedAt().toInstant(java.time.ZoneOffset.UTC));
        assertThat(count("SELECT COUNT(*) FROM scheduled_tasks WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",request)).isEqualTo(3);
    }
    @Test void approveBeforeDeliverySuppressesOriginalButSendsOutcome() {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        service.resolve(actor(seller),request,"APPROVED",null);
        runDue();
        assertThat(noticeStatus(notice)).isEqualTo("FAILED");
        assertThat(errorCode(notice)).startsWith("SUPPRESSED_");
        assertThat(repository.deadline(request,false)).isEmpty();
        assertThat(noticeStatus(notice(request,"CANCELLATION_APPROVED"))).isEqualTo("SENT");
        assertThat(reservationStatus()).isEqualTo("CANCELLED");
    }
    @Test void withdrawBeforeDeliverySuppressesAndRestoresAccepted() {
        long request=create(); service.resolve(actor(buyer),request,"WITHDRAWN","changed mind");
        assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertOccupied();
        assertThat(repository.deadline(request,false)).isEmpty();
        assertThat(repository.find(request).orElseThrow().withdrawnAt()).isNotNull();
    }
    @Test void rejectAfterDeliveryPreservesSentAndCancelsDeadline() {
        long request=create(); long notice=deliverOriginal();
        service.resolve(actor(seller),request,"REJECTED",null);
        assertThat(noticeStatus(notice)).isEqualTo("SENT");
        assertThat(attempts(notice)).isEqualTo(1);
        assertThat(repository.deadline(request,false).orElseThrow().status()).isEqualTo("CANCELLED");
        assertThat(reservationStatus()).isEqualTo("ACCEPTED"); assertOccupied();
    }
    @Test void approveAfterDeliveryCompletesDeadlineAndReleasesOccupancy() {
        long request=create(); deliverOriginal(); service.resolve(actor(seller),request,"APPROVED",null);
        assertThat(repository.deadline(request,false).orElseThrow().status()).isEqualTo("COMPLETED");
        assertThat(reservationStatus()).isEqualTo("CANCELLED");
    }
    @Test void repeatResolutionIsConflictAndDoesNotDuplicateAudit() {
        long request=create(); service.resolve(actor(seller),request,"REJECTED",null);
        assertThatThrownBy(() -> service.resolve(actor(seller),request,"REJECTED",null)).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE action_type='CANCELLATION_REJECTED' AND business_id=?",request)).isEqualTo(1);
    }
    @Test void newRequestAfterRejectionKeepsPreviousHistory() {
        long first=create(); service.resolve(actor(seller),first,"REJECTED",null);
        long next=create(); assertThat(next).isNotEqualTo(first);
        assertThat(repository.ids(reservation)).hasSize(2);
    }
    @Test void reminder24And40AreDeliveredOnceAndDoNotResetDeadline() {
        long request=create(); deliverOriginal(); age(request,24); runDue();
        var deadline=repository.deadline(request,false).orElseThrow();
        assertThat(repository.find(request).orElseThrow().reminded24hAt()).isNotNull();
        long reminder=notice(request,"CANCELLATION_REMINDER_24H"); assertThat(attempts(reminder)).isEqualTo(1);
        age(request,40); runDue();
        assertThat(repository.find(request).orElseThrow().reminded40hAt()).isNotNull();
        assertThat(repository.deadline(request,false).orElseThrow().deadlineAt()).isEqualTo(repository.deadline(request,false).orElseThrow().startedAt().plusHours(48));
        assertThat(deadline.status()).isEqualTo("PENDING");
    }
    @Test void deadlineEscalatesWithoutAutoApprovalOrRelease() {
        long request=create(); deliverOriginal(); age(request,48); runDue();
        assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW"); assertOccupied();
        assertThat(repository.find(request).orElseThrow().status()).isEqualTo("PENDING");
        assertThat(repository.find(request).orElseThrow().escalatedAt()).isNotNull();
        assertThat(repository.deadline(request,false).orElseThrow().status()).isEqualTo("OVERDUE");
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='CANCELLATION_ESCALATED'",request)).isEqualTo(2);
    }
    @Test void responseAtDeadlineCommitsEscalationAndReturnsConflict() {
        long request=create(); deliverOriginal(); age(request,48);
        assertThatThrownBy(() -> service.resolve(actor(seller),request,"APPROVED",null)).isInstanceOf(ApiException.class);
        assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW"); assertOccupied();
    }
    @Test void withdrawAfterEscalationIsForbidden() {
        long request=create(); deliverOriginal(); age(request,48); runDue();
        assertThatThrownBy(() -> service.resolve(actor(buyer),request,"WITHDRAWN",null)).isInstanceOf(ApiException.class);
    }
    @Test void queuedReminderIsSuppressedAtActualSendAfterDeadline() {
        long request=create(); deliverOriginal(); age(request,24);
        assertThat(executor.runOne()).isTrue(); // enqueue 24h reminder, do not send it
        long reminder=notice(request,"CANCELLATION_REMINDER_24H");
        ClaimedTask claim=tasks.claimDue("late-reminder",60).orElseThrow();
        assertThat(claim.businessId()).isEqualTo(reminder);
        age(request,48);
        notifications.send(claim);
        assertThat(noticeStatus(reminder)).isEqualTo("FAILED");
        assertThat(errorCode(reminder)).startsWith("SUPPRESSED_");
    }
    @Test void staleLeaseRollsBackDeliveryDeadlineAndAttempts() {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        ClaimedTask first=tasks.claimDue("first",60).orElseThrow(); expire(first);
        ClaimedTask second=tasks.claimDue("second",60).orElseThrow();
        assertThatThrownBy(() -> notifications.send(first)).isInstanceOf(NotificationDeliverySupport.StaleLease.class);
        assertThat(noticeStatus(notice)).isEqualTo("PENDING"); assertThat(attempts(notice)).isZero();
        assertThat(repository.deadline(request,false)).isEmpty();
        notifications.send(second); assertThat(noticeStatus(notice)).isEqualTo("SENT");
    }
    @Test void expiredLeaseWithoutReclaimAlsoCannotDeliver() {
        long request=create(); var claim=tasks.claimDue("expired",60).orElseThrow(); expire(claim);
        assertThatThrownBy(() -> notifications.send(claim)).isInstanceOf(NotificationDeliverySupport.StaleLease.class);
        assertThat(repository.deadline(request,false)).isEmpty();
    }
    @Test void runningTaskSuppressionMakesLateSuccessAndFailureHarmless() {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        ClaimedTask claim=tasks.claimDue("running",60).orElseThrow();
        service.resolve(actor(buyer),request,"WITHDRAWN",null);
        assertThatThrownBy(() -> notifications.send(claim)).isInstanceOf(NotificationDeliverySupport.StaleLease.class);
        failures.fail(claim,new IllegalStateException("late failure"));
        assertThat(tasks.findById(claim.id()).orElseThrow().status()).isEqualTo("CANCELLED");
        assertThat(attempts(notice)).isEqualTo(1); assertThat(errorCode(notice)).startsWith("SUPPRESSED_");
    }
    @Test void databaseFailureDoesNotCreateDeliveryFailureAttempt() throws Exception {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED"); trigger(true);
        assertThat(executor.runOne()).isTrue();
        assertThat(noticeStatus(notice)).isEqualTo("PENDING"); assertThat(attempts(notice)).isZero();
        assertThat(repository.deadline(request,false)).isEmpty(); assertOccupied();
    }
    @Test void infrastructureExhaustionIsAtomicAndNotAChannelFailure() throws Exception {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        jdbc.update("UPDATE scheduled_tasks SET max_attempts=1 WHERE business_type='NOTIFICATION' AND business_id=?",notice);
        trigger(true); assertThat(executor.runOne()).isTrue();
        assertThat(noticeStatus(notice)).isEqualTo("FAILED"); assertThat(attempts(notice)).isZero();
        assertThat(taskStatus(notice)).isEqualTo("DEAD"); assertOccupied();
        trigger(false); service.resolve(actor(buyer),request,"WITHDRAWN",null);
        assertThat(attempts(notice)).isZero(); assertThat(taskStatus(notice)).isEqualTo("DEAD");
    }
    @Test void reconciliationDoesNotInventAttemptsAndIsIdempotent() {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        jdbc.update("UPDATE scheduled_tasks SET status='DEAD',finished_at=UTC_TIMESTAMP(3) WHERE business_type='NOTIFICATION' AND business_id=?",notice);
        failures.reconcile(notice); failures.reconcile(notice);
        assertThat(noticeStatus(notice)).isEqualTo("FAILED"); assertThat(attempts(notice)).isZero();
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_id=? AND action_type='NOTIFICATION_RECONCILED_FAILED'",notice)).isEqualTo(1);
        assertThat(repository.deadline(request,false)).isEmpty(); assertOccupied();
    }
    @Test void sentNoticeCannotBeOverwrittenByLateFailureOrReconciliation() {
        long request=create(); var claim=tasks.claimDue("send",60).orElseThrow(); notifications.send(claim);
        failures.fail(claim,new IllegalStateException("late")); failures.reconcile(claim.businessId());
        assertThat(noticeStatus(claim.businessId())).isEqualTo("SENT"); assertThat(attempts(claim.businessId())).isEqualTo(1);
        assertThat(repository.deadline(request,false)).isPresent();
    }
    @Test void wrongTaskAssociationRollsBackNoticeAndDeadline() {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        var claim=tasks.claimDue("wrong",60).orElseThrow();
        jdbc.update("UPDATE scheduled_tasks SET idempotency_key=? WHERE id=?","wrong-key:"+claim.id(),claim.id());
        assertThatThrownBy(() -> notifications.send(claim)).isInstanceOf(NotificationDeliverySupport.InvariantFailure.class);
        failures.fail(claim,new NotificationDeliverySupport.InvariantFailure("association"));
        failures.reconcile(notice);
        assertThat(noticeStatus(notice)).isEqualTo("PENDING"); assertThat(attempts(notice)).isZero();
        assertThat(repository.deadline(request,false)).isEmpty();
    }
    @Test void twoParticipantsCreatingConcurrentlyLeaveOnePendingRequest() throws Exception {
        race(() -> service.create(actor(buyer),reservation,"buyer request"), () -> service.create(actor(seller),reservation,"seller request"));
        assertThat(repository.ids(reservation)).hasSize(1); assertOccupied();
    }
    @Test void withdrawRacingWithSendLeavesConsistentDeliveryHistory() throws Exception {
        long request=create(); var claim=tasks.claimDue("race",60).orElseThrow();
        race(() -> { service.resolve(actor(buyer),request,"WITHDRAWN",null); return null; }, () -> { notifications.send(claim); return null; });
        assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        String state=noticeStatus(claim.businessId()); assertThat(state).isIn("SENT","FAILED");
        if (state.equals("SENT")) assertThat(repository.deadline(request,false).orElseThrow().status()).isEqualTo("CANCELLED");
        else assertThat(repository.deadline(request,false)).isEmpty();
        assertThat(attempts(claim.businessId())).isEqualTo(1);
    }
    @Test void approveRacingWithDeadlineCannotReleaseEscalatedReservation() throws Exception {
        long request=create(); deliverOriginal(); age(request,48);
        race(() -> service.resolve(actor(seller),request,"APPROVED",null), () -> { runDue(); return null; });
        assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW"); assertOccupied();
    }
    @Test void apiChecksAuthenticationOwnershipAndValidation() throws Exception {
        mvc.perform(post("/api/reservations/"+reservation+"/cancellation-requests").contentType("application/json").content("{\"reason\":\"test\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reservations/"+reservation+"/cancellation-requests").header("Authorization",token(buyer)).contentType("application/json").content("{\"reason\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations/"+reservation+"/cancellation-requests").header("Authorization",token(buyer)).contentType("application/json").content("{\"reason\":\"test\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING"));
        long request=repository.ids(reservation).get(0);
        mvc.perform(get("/api/cancellation-requests/"+request).header("Authorization",token(outsider))).andExpect(status().isForbidden());
        mvc.perform(post("/api/cancellation-requests/"+request+"/approve").header("Authorization",token(seller))).andExpect(status().isOk());
    }

    @Test void originalNoticeCannotBypassWorkerClaim() {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        assertThatThrownBy(() -> notifications.send(notice)).isInstanceOf(NotificationDeliverySupport.InvariantFailure.class);
        assertThat(noticeStatus(notice)).isEqualTo("PENDING"); assertThat(attempts(notice)).isZero();
    }
    @Test void deadlineTaskInsertFailureRollsBackSentAndSuccessfulAttempt() throws Exception {
        long request=create(); var claim=tasks.claimDue("activation-failure",60).orElseThrow();
        adminSql("CREATE TRIGGER test_c2_deadline_failure BEFORE INSERT ON scheduled_tasks FOR EACH ROW BEGIN IF NEW.business_type='CANCELLATION_REQUEST' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C2 injected deadline task failure'; END IF; END");
        assertThatThrownBy(() -> notifications.send(claim)).isInstanceOf(RuntimeException.class);
        assertThat(noticeStatus(claim.businessId())).isEqualTo("PENDING"); assertThat(attempts(claim.businessId())).isZero();
        assertThat(repository.deadline(request,false)).isEmpty();
        assertThat(repository.find(request).orElseThrow().noticeNotificationId()).isNull();
        assertThat(tasks.findById(claim.id()).orElseThrow().status()).isEqualTo("RUNNING");
        assertThat(count("SELECT COUNT(*) FROM scheduled_tasks WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",request)).isZero();
    }
    @Test void auditFailureRollsBackFailureHandlerTaskAndNotificationUpdates() throws Exception {
        long request=create(); long notice=notice(request,"CANCELLATION_REQUESTED");
        jdbc.update("UPDATE scheduled_tasks SET max_attempts=1 WHERE business_type='NOTIFICATION' AND business_id=?",notice);
        var claim=tasks.claimDue("failure-audit",60).orElseThrow();
        adminSql("CREATE TRIGGER test_c2_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action_type='NOTIFICATION_PROCESSING_EXHAUSTED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C2 injected audit failure'; END IF; END");
        assertThatThrownBy(() -> failures.fail(claim,new IllegalStateException("infrastructure"))).isInstanceOf(RuntimeException.class);
        assertThat(tasks.findById(claim.id()).orElseThrow().status()).isEqualTo("RUNNING");
        assertThat(noticeStatus(notice)).isEqualTo("PENDING"); assertThat(attempts(notice)).isZero();
    }
    @Test void earlyReminderTaskCannotSendBefore24Hours() {
        long request=create(); deliverOriginal();
        jdbc.update("UPDATE scheduled_tasks SET scheduled_at=UTC_TIMESTAMP(3) WHERE business_type='CANCELLATION_REQUEST' AND business_id=? AND task_type='CANCELLATION_REMINDER_24H'",request);
        var claim=tasks.claimDue("early-reminder",60).orElseThrow();
        assertThatThrownBy(() -> service.runTask(claim)).isInstanceOf(IllegalStateException.class);
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='CANCELLATION_REMINDER_24H'",request)).isZero();
    }
    @Test void lockTimeout1205DoesNotManufactureAttemptAndLaterRetrySucceeds() throws Exception {
        long request=create(); var claim=tasks.claimDue("lock-timeout",60).orElseThrow();
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try(Connection locked=dataSource.getConnection()) {
            locked.setAutoCommit(false);
            try(PreparedStatement sql=locked.prepareStatement("SELECT id FROM cancellation_requests WHERE id=? FOR UPDATE")) {
                sql.setLong(1,request); sql.executeQuery().close();
            }
            Future<Throwable> result=pool.submit(() -> catchThrowable(() -> notifications.send(claim)));
            Throwable failure=result.get(12,TimeUnit.SECONDS);
            assertThat(failure).isNotNull();
            Throwable cause=failure; while(cause.getCause()!=null) cause=cause.getCause();
            assertThat(cause).isInstanceOf(SQLException.class);
            assertThat(((SQLException)cause).getErrorCode()).isEqualTo(1205);
            assertThat(attempts(claim.businessId())).isZero(); assertThat(repository.deadline(request,false)).isEmpty();
            locked.rollback();
            notifications.send(claim); assertThat(noticeStatus(claim.businessId())).isEqualTo("SENT");
        } finally { pool.shutdownNow(); }
    }

    @Test void businessAuditFailureRollsBackCancellationAndOutbox() throws Exception {
        adminSql("CREATE TRIGGER test_c2_business_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action_type='CANCELLATION_REQUESTED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C2 injected business audit failure'; END IF; END");
        assertThatThrownBy(this::create).isInstanceOf(RuntimeException.class);
        assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        assertThat(repository.ids(reservation)).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM cancellation_requests WHERE reservation_id=?",reservation)).isZero();
    }
    @Test void realDeadlock1213RetriesTheDeliveryTransactionWithoutDuplicateAttempts(CapturedOutput output) throws Exception {
        long request=create(); var claim=tasks.claimDue("deadlock-retry",60).orElseThrow();
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try(Connection blocker=dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try(PreparedStatement lock=blocker.prepareStatement("SELECT id FROM cancellation_requests WHERE id=? FOR UPDATE")) {
                lock.setLong(1,request); lock.executeQuery().close();
            }
            // Make the reverse-order test transaction heavier, so InnoDB selects the service as victim.
            // This is test-only fault injection; production paths never lock request before product.
            try(PreparedStatement insert=blocker.prepareStatement("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,'USER',?,'C2_DEADLOCK_WEIGHT','CANCELLATION_REQUEST',?,'test-only lock weight')")) {
                for(int i=0;i<80;i++) { insert.setLong(1,ids.nextId()); insert.setLong(2,buyer); insert.setLong(3,request); insert.executeUpdate(); }
            }
            Future<?> sending=pool.submit(() -> notifications.send(claim));
            boolean serviceHoldsProduct=false;
            try(Connection probe=dataSource.getConnection(); PreparedStatement lock=probe.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE NOWAIT")) {
                probe.setAutoCommit(false); lock.setLong(1,product);
                for(int i=0;i<100;i++) {
                    try { lock.executeQuery().close(); probe.rollback(); }
                    catch(SQLException e) { probe.rollback(); if(e.getErrorCode()==3572) { serviceHoldsProduct=true; break; } throw e; }
                    Thread.sleep(5);
                }
            }
            assertThat(serviceHoldsProduct).as("delivery holds product and waits on request").isTrue();
            try(PreparedStatement reverse=blocker.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) {
                reverse.setLong(1,product); reverse.executeQuery().close();
            }
            blocker.commit();
            sending.get(15,TimeUnit.SECONDS);
            assertThat(output.getAll()).contains("Retrying transaction after MySQL error 1213");
            assertThat(noticeStatus(claim.businessId())).isEqualTo("SENT");
            assertThat(attempts(claim.businessId())).isEqualTo(1);
            assertThat(repository.deadline(request,false)).isPresent(); assertOccupied();
        } finally { pool.shutdownNow(); }
    }

    private void adminSql(String... commands) throws Exception {
        try(Connection c=DriverManager.getConnection(System.getenv("TEST_FLYWAY_DB_URL"),System.getenv("TEST_FLYWAY_DB_USERNAME"),System.getenv("TEST_FLYWAY_DB_PASSWORD")); Statement statement=c.createStatement()) {
            for(String command:commands) statement.execute(command);
        }
    }

    private long user() {
        long id=ids.nextId(); users.add(id);
        jdbc.update("INSERT INTO users(id,username,email,password_hash,display_name,status) VALUES (?,?,?,'test-hash','C2 tester','ACTIVE')",id,"c2_"+id,"c2_"+id+"@example.com");
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,1)",id); return id;
    }
    private AuthenticatedUser actor(long id) { return new AuthenticatedUser(id,"c2","C2",Set.of("USER")); }
    private String token(long id) { return "Bearer "+jwt.createAccessToken(id,Set.of("USER")); }
    private long create() { return service.create(actor(buyer),reservation,"cannot attend").id(); }
    private long notice(long request, String type) { return jdbc.queryForObject("SELECT id FROM notifications WHERE business_type='CANCELLATION_REQUEST' AND business_id=? AND notification_type=? ORDER BY id LIMIT 1",Long.class,request,type); }
    private long deliverOriginal() { var claim=tasks.claimDue("original",60).orElseThrow(); notifications.send(claim); return claim.businessId(); }
    private String reservationStatus() { return jdbc.queryForObject("SELECT status FROM reservations WHERE id=?",String.class,reservation); }
    private String noticeStatus(long id) { return jdbc.queryForObject("SELECT delivery_status FROM notifications WHERE id=?",String.class,id); }
    private String taskStatus(long notice) { return jdbc.queryForObject("SELECT status FROM scheduled_tasks WHERE idempotency_key=?",String.class,"send-notification:"+notice); }
    private int attempts(long notice) { return count("SELECT COUNT(*) FROM notification_delivery_attempts WHERE notification_id=?",notice); }
    private String errorCode(long notice) { return jdbc.queryForObject("SELECT error_code FROM notification_delivery_attempts WHERE notification_id=? ORDER BY attempt_no DESC LIMIT 1",String.class,notice); }
    private int count(String sql,long id) { return jdbc.queryForObject(sql,Integer.class,id); }
    private void assertOccupied() { assertThat(jdbc.queryForObject("SELECT active_product_id FROM reservations WHERE id=?",Long.class,reservation)).isEqualTo(product); }
    private void expire(ClaimedTask claim) { jdbc.update("UPDATE scheduled_tasks SET lease_expires_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 SECOND) WHERE id=?",claim.id()); }
    private void runDue() { for(int i=0;i<20;i++) if(!executor.runOne()) return; throw new AssertionError("Too many tasks"); }
    private void age(long request,int hours) {
        var deadline=repository.deadline(request,false).orElseThrow(); LocalDateTime start=repository.now().minusHours(hours).minusSeconds(1);
        jdbc.update("UPDATE notifications SET sent_at=? WHERE id=?",start,deadline.notificationId());
        jdbc.update("UPDATE case_deadlines SET started_at=?,deadline_at=? WHERE id=?",start,start.plusHours(48),deadline.id());
        for(int hour:new int[]{24,40,48}) jdbc.update("UPDATE scheduled_tasks SET scheduled_at=? WHERE business_type='CANCELLATION_REQUEST' AND business_id=? AND task_type=?",start.plusHours(hour),request,hour==48?"CANCELLATION_ESCALATE_48H":"CANCELLATION_REMINDER_"+hour+"H");
    }
    private void trigger(boolean create) throws Exception {
        try(Connection c=DriverManager.getConnection(System.getenv("TEST_FLYWAY_DB_URL"),System.getenv("TEST_FLYWAY_DB_USERNAME"),System.getenv("TEST_FLYWAY_DB_PASSWORD")); Statement s=c.createStatement()) {
            s.execute("DROP TRIGGER IF EXISTS test_c2_attempt_failure");
            if(create) s.execute("CREATE TRIGGER test_c2_attempt_failure BEFORE INSERT ON notification_delivery_attempts FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='C2 injected attempt persistence failure'");
        }
    }
    private void race(Callable<?> a,Callable<?> b) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(2); CountDownLatch start=new CountDownLatch(1);
        try {
            Future<?> one=pool.submit(() -> { start.await(); try { return a.call(); } catch(ApiException|NotificationDeliverySupport.StaleLease e) { return e; } });
            Future<?> two=pool.submit(() -> { start.await(); try { return b.call(); } catch(ApiException|NotificationDeliverySupport.StaleLease e) { return e; } });
            start.countDown(); one.get(20,TimeUnit.SECONDS); two.get(20,TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
    }
}

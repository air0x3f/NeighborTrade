package com.neighbortrade.module.reservation;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.ScheduledTaskExecutor;
import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.module.reservation.dto.TradeArrangementResponse;
import com.neighbortrade.module.reservation.repository.TradeArrangementRepository;
import com.neighbortrade.module.reservation.service.CancellationService;
import com.neighbortrade.module.reservation.service.TradeArrangementService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.security.jwt.JwtService;
import org.junit.jupiter.api.*;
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
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Tests the real V3/V6 tables, transactions, generated-column uniqueness and concurrent row locks. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TradeArrangementIntegrationTest {
    private static final Instant TIME = Instant.parse("2027-01-10T03:00:00Z");
    private static final String PRIVATE_ADDRESS = "private-address-for-participants-only";
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired TradeArrangementService service;
    @Autowired TradeArrangementRepository repository;
    @Autowired CancellationService cancellations;
    @Autowired ScheduledTaskExecutor executor;
    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    long buyer, seller, outsider, category, product, reservation;
    private final List<Long> users = new ArrayList<>();

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET SESSION innodb_lock_wait_timeout=1, time_zone='+00:00'");
    }

    @BeforeEach void setup() {
        buyer = user(); seller = user(); outsider = user();
        category = ids.nextId(); product = ids.nextId(); reservation = ids.nextId();
        jdbc.update("INSERT INTO categories(id,category_code,name,is_active) VALUES (?,?,?,1)", category, "t3_" + category, "Trade test");
        jdbc.update("""
                INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                province_code,city_code,district_code,location_text,audit_status,listing_status)
                VALUES (?,?,?,'Trade product','Trade test description',20,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED')
                """, product, seller, category);
        jdbc.update("""
                INSERT INTO reservations(id,product_id,buyer_id,seller_id,status,respond_by_at,accepted_at)
                VALUES (?,?,?,?,'ACCEPTED',DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 24 HOUR),UTC_TIMESTAMP(3))
                """, reservation, product, buyer, seller);
    }

    @AfterEach void cleanup() throws Exception {
        com.neighbortrade.support.GovernanceFixtureCleanup.casesForReservation(jdbc,reservation);
        adminSql("DROP TRIGGER IF EXISTS test_t3_activation_failure", "DROP TRIGGER IF EXISTS test_t3_audit_failure",
                "DROP TRIGGER IF EXISTS test_t3_outbox_failure");
        for (long request : jdbc.queryForList("SELECT id FROM cancellation_requests WHERE reservation_id=?", Long.class, reservation)) {
            jdbc.update("DELETE FROM case_deadlines WHERE case_type='CANCELLATION_REQUEST' AND case_id=?", request);
            jdbc.update("UPDATE cancellation_requests SET notice_notification_id=NULL WHERE id=?", request);
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='CANCELLATION_REQUEST' AND business_id=?", request);
            jdbc.update("DELETE FROM cancellation_requests WHERE id=?", request);
            cleanNotices("CANCELLATION_REQUEST", request);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='CANCELLATION_REQUEST' AND business_id=?", request);
        }
        for (var row : repository.history(reservation)) {
            cleanNotices("TRADE_ARRANGEMENT", row.id());
            jdbc.update("DELETE FROM audit_logs WHERE business_type='TRADE_ARRANGEMENT' AND business_id=?", row.id());
        }
        jdbc.update("DELETE FROM trade_arrangements WHERE reservation_id=?", reservation);
        jdbc.update("DELETE FROM reservations WHERE id=?", reservation);
        jdbc.update("DELETE FROM products WHERE id=?", product);
        jdbc.update("DELETE FROM categories WHERE id=?", category);
        for (long user : users) {
            jdbc.update("DELETE FROM audit_logs WHERE actor_id=?", user);
            jdbc.update("DELETE FROM user_roles WHERE user_id=?", user);
            jdbc.update("DELETE FROM account_sessions WHERE user_id=?", user);
            jdbc.update("DELETE FROM users WHERE id=?", user);
        }
        users.clear();
    }

    @Test void firstProposalIsPendingAndNeitherPartyIsImplicitlyConfirmed() {
        var row = create(0, "meeting point", "notes");
        assertThat(row.versionNo()).isEqualTo(1);
        assertThat(row.status()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(row.keyChange()).isTrue();
        assertThat(row.createdBy()).isEqualTo(buyer);
        assertThat(row.buyerConfirmedAt()).isNull(); assertThat(row.sellerConfirmedAt()).isNull();
        assertThat(effectiveCount()).isZero(); assertOccupied();
    }
    @Test void sellerCanProposeAndBuyerCanConfirmFirst() {
        var row = service.create(actor(seller), reservation, input(0, "point", "notes"));
        assertThat(row.createdBy()).isEqualTo(seller);
        assertThat(service.confirm(actor(buyer), row.id()).status()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(service.confirm(actor(seller), row.id()).status()).isEqualTo("CONFIRMED");
    }
    @Test void oneConfirmationLeavesProposalPending() {
        var row = create(0, "point", null);
        var result = service.confirm(actor(buyer), row.id());
        assertThat(result.buyerConfirmedAt()).isNotNull(); assertThat(result.sellerConfirmedAt()).isNull();
        assertThat(result.status()).isEqualTo("PENDING_CONFIRMATION"); assertThat(effectiveCount()).isZero();
    }
    @Test void repeatedConfirmationIsIdempotent() {
        var row = create(0, "point", null);
        var first = service.confirm(actor(buyer), row.id());
        var repeat = service.confirm(actor(buyer), row.id());
        assertThat(repeat.buyerConfirmedAt()).isEqualTo(first.buyerConfirmedAt());
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_id=? AND action_type='TRADE_ARRANGEMENT_PARTY_CONFIRMED'", row.id())).isEqualTo(1);
    }
    @Test void bothConfirmationsActivateVersionAndNeverSellTheProduct() {
        var row = confirmedFirst();
        assertThat(row.status()).isEqualTo("CONFIRMED"); assertThat(row.confirmedAt()).isNotNull();
        assertThat(effectiveCount()).isEqualTo(1); assertOccupied();
        assertThat(jdbc.queryForObject("SELECT listing_status FROM products WHERE id=?", String.class, product)).isEqualTo("LISTED");
    }
    @Test void changedMaterialTermsKeepOldEffectiveUntilBothNewConfirmations() {
        var old = confirmedFirst(); var next = create(1, "new meeting point", "new notes");
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("CONFIRMED");
        service.confirm(actor(buyer), next.id());
        assertThat(service.detail(actor(seller), old.id()).status()).isEqualTo("CONFIRMED");
        var active = service.confirm(actor(seller), next.id());
        assertThat(active.status()).isEqualTo("CONFIRMED");
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("SUPERSEDED");
        assertThat(service.detail(actor(buyer), old.id()).supersededAt()).isNotNull();
        assertThat(effectiveCount()).isEqualTo(1);
    }
    @Test void rejectionPreservesOldEffectiveAndOriginalProposalContent() {
        var old = confirmedFirst(); var next = create(1, "different point", "notes");
        service.confirm(actor(buyer), next.id());
        var rejected = service.reject(actor(seller), next.id(), "cannot attend there");
        assertThat(rejected.status()).isEqualTo("REJECTED"); assertThat(rejected.rejectionReason()).isEqualTo("cannot attend there");
        assertThat(rejected.handoverLocation()).isEqualTo("different point"); assertThat(rejected.buyerConfirmedAt()).isNotNull();
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("CONFIRMED");
    }
    @Test void requesterCanWithdrawOwnProposalUsingReasonedRejection() {
        var row = create(0, "point", null);
        assertThat(service.reject(actor(buyer), row.id(), "replace my proposal").status()).isEqualTo("REJECTED");
        assertThat(create(1, "another point", null).versionNo()).isEqualTo(2);
    }
    @Test void repeatedIdenticalRejectionDoesNotDuplicateHistory() {
        var row = create(0, "point", null);
        service.reject(actor(seller), row.id(), "no"); service.reject(actor(seller), row.id(), "no");
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_id=? AND action_type='TRADE_ARRANGEMENT_REJECTED'", row.id())).isEqualTo(1);
        assertThatThrownBy(() -> service.reject(actor(seller), row.id(), "different reason")).isInstanceOf(ApiException.class);
    }
    @Test void staleExpectedVersionDoesNotCreateNewHistory() {
        var old = confirmedFirst();
        assertThatThrownBy(() -> create(0, "another point", null)).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TRADE_ARRANGEMENT_VERSION_CONFLICT));
        assertThat(service.history(actor(buyer), reservation)).hasSize(1);
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("CONFIRMED");
    }
    @Test void secondOutstandingProposalIsRejected() {
        create(0, "first", null);
        assertThatThrownBy(() -> create(1, "second", null)).isInstanceOf(ApiException.class);
        assertThat(service.history(actor(buyer), reservation)).hasSize(1);
    }
    @Test void notesOnlyVersionPreservesConsentAndImmutableHistory() {
        var old = confirmedFirst(); var note = create(1, "point", "new notes");
        assertThat(note.status()).isEqualTo("CONFIRMED"); assertThat(note.keyChange()).isFalse();
        assertThat(note.buyerConfirmedAt()).isEqualTo(old.buyerConfirmedAt());
        assertThat(note.sellerConfirmedAt()).isEqualTo(old.sellerConfirmedAt());
        assertThat(service.detail(actor(buyer), old.id()).notes()).isEqualTo("original notes");
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("SUPERSEDED");
        assertThat(effectiveCount()).isEqualTo(1);
    }
    @Test void identicalContentCannotCreateAnEmptyVersion() {
        confirmedFirst(); assertThatThrownBy(() -> create(1, "point", "original notes")).isInstanceOf(ApiException.class);
        assertThat(repository.history(reservation)).hasSize(1);
    }
    @Test void notesUpdateCannotBypassOutstandingMaterialProposal() {
        confirmedFirst(); create(1, "new point", "notes");
        assertThatThrownBy(() -> create(2, "point", "just notes")).isInstanceOf(ApiException.class);
        assertThat(repository.history(reservation)).hasSize(2);
    }
    @Test void changingContactDetailsIsMaterial() {
        confirmedFirst();
        var request = new CreateTradeArrangementRequest(1, "IN_PERSON", TIME, "point", null, "new contact", "terms", "original notes");
        assertThat(service.create(actor(buyer), reservation, request).status()).isEqualTo("PENDING_CONFIRMATION");
    }
    @Test void mailAddressIsStoredButNeverAppearsInNotificationOrAuditSummaries() {
        var row = service.create(actor(buyer), reservation,
                new CreateTradeArrangementRequest(0, "MAIL", null, null, PRIVATE_ADDRESS, "contact", "terms", null));
        assertThat(row.shippingAddress()).isEqualTo(PRIVATE_ADDRESS);
        runDue();
        assertThat(jdbc.queryForObject("SELECT content FROM notifications WHERE business_type='TRADE_ARRANGEMENT' AND business_id=?", String.class, row.id())).doesNotContain(PRIVATE_ADDRESS);
        assertThat(jdbc.queryForObject("SELECT summary FROM audit_logs WHERE business_type='TRADE_ARRANGEMENT' AND business_id=?", String.class, row.id())).doesNotContain(PRIVATE_ADDRESS);
    }
    @Test void supersededOrRejectedVersionsCannotBeReactivated() {
        var old = confirmedFirst(); create(1, "point", "new notes");
        assertThatThrownBy(() -> service.confirm(actor(buyer), old.id())).isInstanceOf(ApiException.class);
        var pending = create(2, "new point", "notes"); service.reject(actor(seller), pending.id(), "no");
        assertThatThrownBy(() -> service.confirm(actor(buyer), pending.id())).isInstanceOf(ApiException.class);
    }
    @Test void pendingReservationCannotCreateAgreement() {
        jdbc.update("UPDATE reservations SET status='PENDING' WHERE id=?", reservation);
        assertThatThrownBy(() -> create(0, "point", null)).isInstanceOf(ApiException.class);
    }
    @Test void cancellationFreezesWritesAndRejectionResumesTheSamePendingProposal() {
        var row = create(0, "point", null); service.confirm(actor(buyer), row.id());
        long request = cancellations.create(actor(buyer), reservation, "consider cancelling").id();
        assertThatThrownBy(() -> service.confirm(actor(seller), row.id())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.reject(actor(seller), row.id(), "no")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> create(1, "new point", null)).isInstanceOf(ApiException.class);
        cancellations.resolve(actor(seller), request, "REJECTED", null);
        assertThat(service.confirm(actor(seller), row.id()).status()).isEqualTo("CONFIRMED");
    }
    @Test void cancelledReservationRetainsReadableHistoryAndForbidsWrites() {
        var row = confirmedFirst(); long request = cancellations.create(actor(buyer), reservation, "cancel").id();
        cancellations.resolve(actor(seller), request, "APPROVED", null);
        assertThat(service.history(actor(seller), reservation)).hasSize(1);
        assertThat(service.detail(actor(buyer), row.id()).status()).isEqualTo("CONFIRMED");
        assertThatThrownBy(() -> create(1, "point", "notes")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.confirm(actor(buyer), row.id())).isInstanceOf(ApiException.class);
    }
    @Test void platformReviewFreezesWritesButNotParticipantHistory() {
        var row = create(0, "point", null);
        jdbc.update("UPDATE reservations SET status='PLATFORM_REVIEW' WHERE id=?", reservation);
        assertThat(service.history(actor(buyer), reservation)).hasSize(1);
        assertThatThrownBy(() -> service.confirm(actor(seller), row.id())).isInstanceOf(ApiException.class);
    }
    @Test void outsiderCannotReadProposeConfirmOrReject() {
        var row = create(0, "point", null);
        assertThatThrownBy(() -> service.detail(actor(outsider), row.id())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.history(actor(outsider), reservation)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.create(actor(outsider), reservation, input(1, "point", null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.confirm(actor(outsider), row.id())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.reject(actor(outsider), row.id(), "no")).isInstanceOf(ApiException.class);
    }
    @Test void blankAndOversizedRejectionReasonsAreRejected() {
        var row = create(0, "point", null);
        assertThatThrownBy(() -> service.reject(actor(buyer), row.id(), " ")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.reject(actor(buyer), row.id(), "x".repeat(1001))).isInstanceOf(ApiException.class);
        assertThat(service.detail(actor(buyer), row.id()).status()).isEqualTo("PENDING_CONFIRMATION");
    }
    @Test void sourceVersionIsValidatedForDirectServiceCalls() {
        assertThatThrownBy(() -> service.create(actor(buyer), reservation, input(null, "point", null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.create(actor(buyer), reservation, input(-1, "point", null))).isInstanceOf(ApiException.class);
    }
    @Test void simultaneousInitialProposalsCommitOneVersion() throws Exception {
        var results = race(() -> create(0, "buyer point", null), () -> service.create(actor(seller), reservation, input(0, "seller point", null)));
        assertThat(results.stream().filter(TradeArrangementResponse.class::isInstance).count()).isEqualTo(1);
        assertThat(repository.history(reservation)).hasSize(1); assertThat(repository.history(reservation).get(0).versionNo()).isEqualTo(1);
    }
    @Test void simultaneousConfirmationsProduceExactlyOneEffectiveVersion() throws Exception {
        var row = create(0, "point", null);
        race(() -> service.confirm(actor(buyer), row.id()), () -> service.confirm(actor(seller), row.id()));
        assertThat(service.detail(actor(buyer), row.id()).status()).isEqualTo("CONFIRMED"); assertThat(effectiveCount()).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_id=? AND action_type='TRADE_ARRANGEMENT_CONFIRMED'", row.id())).isEqualTo(1);
    }
    @Test void confirmationRacingWithRejectionHasOneConsistentOutcome() throws Exception {
        var old = confirmedFirst(); var row = create(1, "next point", null); service.confirm(actor(buyer), row.id());
        race(() -> service.confirm(actor(seller), row.id()), () -> service.reject(actor(buyer), row.id(), "withdraw"));
        var actual = service.detail(actor(buyer), row.id());
        assertThat(actual.status()).isIn("CONFIRMED", "REJECTED"); assertThat(effectiveCount()).isEqualTo(1);
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo(actual.status().equals("CONFIRMED") ? "SUPERSEDED" : "CONFIRMED");
    }
    @Test void confirmationRacingWithCancellationCannotBypassReservationFreeze() throws Exception {
        var row = create(0, "point", null); service.confirm(actor(buyer), row.id());
        race(() -> service.confirm(actor(seller), row.id()), () -> cancellations.create(actor(buyer), reservation, "cancel"));
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id=?", String.class, reservation)).isEqualTo("CANCEL_PENDING");
        assertThatThrownBy(() -> service.confirm(actor(seller), row.id())).isInstanceOf(ApiException.class); assertOccupied();
    }
    @Test void failureAfterOldVersionIsSupersededRollsBackBothVersionsAndSecondConsent() throws Exception {
        var old = confirmedFirst(); var next = create(1, "new point", null); service.confirm(actor(buyer), next.id());
        adminSql("CREATE TRIGGER test_t3_activation_failure BEFORE UPDATE ON trade_arrangements FOR EACH ROW BEGIN IF NEW.status='CONFIRMED' AND OLD.status='PENDING_CONFIRMATION' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T3 activation failure'; END IF; END");
        assertThatThrownBy(() -> service.confirm(actor(seller), next.id())).isInstanceOf(RuntimeException.class);
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("CONFIRMED");
        var pending = service.detail(actor(buyer), next.id()); assertThat(pending.status()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(pending.sellerConfirmedAt()).isNull(); assertThat(effectiveCount()).isEqualTo(1);
    }
    @Test void notesVersionInsertFailureRestoresPreviousEffectiveVersion() throws Exception {
        var old = confirmedFirst();
        adminSql("CREATE TRIGGER test_t3_outbox_failure BEFORE INSERT ON notifications FOR EACH ROW BEGIN IF NEW.notification_type='TRADE_ARRANGEMENT_NOTES_UPDATED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T3 outbox failure'; END IF; END");
        assertThatThrownBy(() -> create(1, "point", "new notes")).isInstanceOf(RuntimeException.class);
        assertThat(repository.history(reservation)).hasSize(1);
        assertThat(service.detail(actor(buyer), old.id()).status()).isEqualTo("CONFIRMED"); assertThat(effectiveCount()).isEqualTo(1);
    }
    @Test void failedAuditRollsBackProposalOutboxAndTasks() throws Exception {
        adminSql("CREATE TRIGGER test_t3_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.business_type='TRADE_ARRANGEMENT' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T3 audit failure'; END IF; END");
        assertThatThrownBy(() -> create(0, "point", null)).isInstanceOf(RuntimeException.class);
        assertThat(repository.history(reservation)).isEmpty(); assertOccupied();
    }
    @Test void failedOutboxTaskRollsBackProposalAndAudit() throws Exception {
        adminSql("CREATE TRIGGER test_t3_outbox_failure BEFORE INSERT ON scheduled_tasks FOR EACH ROW BEGIN IF NEW.task_type='SEND_NOTIFICATION' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='T3 task failure'; END IF; END");
        assertThatThrownBy(() -> create(0, "point", null)).isInstanceOf(RuntimeException.class);
        assertThat(repository.history(reservation)).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE actor_id=? AND business_type='TRADE_ARRANGEMENT'", buyer)).isZero();
    }
    @Test void realMysqlLockTimeoutDoesNotLeaveProposalArtifacts() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) {
                lock.setLong(1, product); lock.executeQuery().close();
            }
            Throwable error = pool.submit(() -> catchThrowable(() -> create(0, "point", null))).get(12, TimeUnit.SECONDS);
            assertThat(error).isNotNull(); Throwable root = error; while (root.getCause() != null) root = root.getCause();
            assertThat(root).isInstanceOf(SQLException.class); assertThat(((SQLException) root).getErrorCode()).isEqualTo(1205);
            assertThat(repository.history(reservation)).isEmpty(); blocker.rollback();
            assertThat(create(0, "point", null).versionNo()).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
    @Test void apiRequiresAuthenticationAndValidFieldsAndIgnoresClientLifecycleFlags() throws Exception {
        String path = "/api/reservations/" + reservation + "/trade-arrangements";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", token(buyer)).contentType("application/json").content("{\"tradeMethod\":\"IN_PERSON\",\"handoverLocation\":\"point\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization", token(buyer)).contentType("application/json").content("{\"expectedLatestVersion\":0,\"tradeMethod\":\"MAIL\",\"shippingAddress\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization", token(buyer)).contentType("application/json").content("{\"expectedLatestVersion\":0,\"tradeMethod\":\"IN_PERSON\",\"handoverLocation\":\"point\",\"keyChange\":false,\"status\":\"CONFIRMED\",\"createdBy\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING_CONFIRMATION"))
                .andExpect(jsonPath("$.data.keyChange").value(true)).andExpect(jsonPath("$.data.createdBy").value(buyer));
    }
    @Test void apiConfirmationHistoryAndRejectionUseTheDocumentedContract() throws Exception {
        var row = create(0, "point", null);
        mvc.perform(get("/api/reservations/" + reservation + "/trade-arrangements").header("Authorization", token(seller))).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(row.id()));
        mvc.perform(post("/api/trade-arrangements/" + row.id() + "/confirm").header("Authorization", token(buyer))).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING_CONFIRMATION"));
        mvc.perform(post("/api/trade-arrangements/" + row.id() + "/reject").header("Authorization", token(seller)).contentType("application/json").content("{\"reason\":\"different location needed\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"));
    }
    @Test void adminOrAuditorRoleDoesNotExposePrivateAddressToNonparticipant() throws Exception {
        var row = service.create(actor(buyer), reservation, new CreateTradeArrangementRequest(0, "MAIL", null, null, PRIVATE_ADDRESS, null, null, null));
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,3)", outsider);
        String body = mvc.perform(get("/api/trade-arrangements/" + row.id()).header("Authorization", token(outsider))).andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(PRIVATE_ADDRESS);
        jdbc.update("DELETE FROM user_roles WHERE user_id=?", outsider); jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,2)", outsider);
        mvc.perform(get("/api/trade-arrangements/" + row.id()).header("Authorization", token(outsider))).andExpect(status().isForbidden());
        mvc.perform(get("/api/trade-arrangements/" + row.id()).header("Authorization", token(seller))).andExpect(status().isOk()).andExpect(jsonPath("$.data.shippingAddress").value(PRIVATE_ADDRESS));
    }

    private long user() {
        long id = ids.nextId(); users.add(id);
        jdbc.update("INSERT INTO users(id,username,email,password_hash,display_name,status) VALUES (?,?,?,'fixture-hash','Trade tester','ACTIVE')", id, "t3_" + id, "t3_" + id + "@example.com");
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,1)", id); return id;
    }
    private AuthenticatedUser actor(long id) { return new AuthenticatedUser(id, "trade", "Trade", Set.of("USER")); }
    private String token(long id) { return "Bearer " + jwt.createAccessToken(id, Set.of("USER")); }
    private CreateTradeArrangementRequest input(Integer version, String location, String notes) { return new CreateTradeArrangementRequest(version, "IN_PERSON", TIME, location, null, "contact", "terms", notes); }
    private TradeArrangementResponse create(int version, String location, String notes) { return service.create(actor(buyer), reservation, input(version, location, notes)); }
    private TradeArrangementResponse confirmedFirst() {
        var row = create(0, "point", "original notes"); service.confirm(actor(buyer), row.id()); return service.confirm(actor(seller), row.id());
    }
    private int effectiveCount() { return count("SELECT COUNT(*) FROM trade_arrangements WHERE reservation_id=? AND status='CONFIRMED'", reservation); }
    private int count(String sql, long id) { return jdbc.queryForObject(sql, Integer.class, id); }
    private void assertOccupied() { assertThat(jdbc.queryForObject("SELECT active_product_id FROM reservations WHERE id=?", Long.class, reservation)).isEqualTo(product); }
    private void runDue() { for (int i = 0; i < 30; i++) if (!executor.runOne()) return; throw new AssertionError("Too many tasks"); }
    private void cleanNotices(String type, long id) {
        for (long notice : jdbc.queryForList("SELECT id FROM notifications WHERE business_type=? AND business_id=?", Long.class, type, id)) {
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='NOTIFICATION' AND business_id=?", notice);
            jdbc.update("DELETE FROM notification_delivery_attempts WHERE notification_id=?", notice);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='NOTIFICATION' AND business_id=?", notice);
            jdbc.update("DELETE FROM notifications WHERE id=?", notice);
        }
    }
    private void adminSql(String... commands) throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("TEST_FLYWAY_DB_URL"), System.getenv("TEST_FLYWAY_DB_USERNAME"), System.getenv("TEST_FLYWAY_DB_PASSWORD")); Statement statement = connection.createStatement()) {
            for (String command : commands) statement.execute(command);
        }
    }
    private List<Object> race(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2); CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Object> first = pool.submit(() -> { start.await(); try { return a.call(); } catch (ApiException e) { return e; } });
            Future<Object> second = pool.submit(() -> { start.await(); try { return b.call(); } catch (ApiException e) { return e; } });
            start.countDown(); return List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }
}

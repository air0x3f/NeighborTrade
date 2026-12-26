package com.neighbortrade.support;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.ScheduledTaskExecutor;
import com.neighbortrade.module.reservation.dto.CompletionResponse;
import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.module.reservation.repository.TradeArrangementRepository;
import com.neighbortrade.module.reservation.service.CompletionService;
import com.neighbortrade.module.reservation.service.CancellationService;
import com.neighbortrade.module.reservation.service.ReservationService;
import com.neighbortrade.module.reservation.service.TradeArrangementService;
import com.neighbortrade.module.review.service.ReviewService;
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
import static org.assertj.core.api.Assertions.assertThat;

/** Real MySQL fixture shared by completion/review tests. Only this test's records are removed. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class CompletedTradeFixture {
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected DataSource dataSource;
    @Autowired protected SnowflakeIdGenerator ids;
    @Autowired protected CompletionService completions;
    @Autowired protected TradeArrangementService agreements;
    @Autowired protected TradeArrangementRepository arrangementRows;
    @Autowired protected CancellationService cancellations;
    @Autowired protected ReservationService reservationService;
    @Autowired protected ReviewService reviews;
    @Autowired protected ScheduledTaskExecutor executor;
    @Autowired protected MockMvc mvc;
    @Autowired protected JwtService jwt;
    protected long buyer, seller, outsider, category, product, reservation;
    private final List<Long> users = new ArrayList<>();

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        String prefix = "jdbc:mysql://127.0.0.1:3308/neighbortrade_backend_test?";
        for (String key : List.of("TEST_DB_URL", "TEST_FLYWAY_DB_URL")) {
            String value = System.getenv(key);
            if (value != null && !value.startsWith(prefix)) throw new IllegalStateException("Unsafe completion/review test database target");
        }
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET SESSION innodb_lock_wait_timeout=1, time_zone='+00:00'");
    }

    @BeforeEach protected void fixture() {
        buyer = user(); seller = user(); outsider = user();
        category = ids.nextId(); product = ids.nextId(); reservation = ids.nextId();
        jdbc.update("INSERT INTO categories(id,category_code,name,is_active) VALUES (?,?,?,1)", category, "t4_" + category, "Completion test");
        jdbc.update("""
                INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                province_code,city_code,district_code,location_text,audit_status,listing_status)
                VALUES (?,?,?,'Completion product','Completion test description',20,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED')
                """, product, seller, category);
        jdbc.update("""
                INSERT INTO reservations(id,product_id,buyer_id,seller_id,status,respond_by_at,accepted_at)
                VALUES (?,?,?,?,'ACCEPTED',DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 24 HOUR),UTC_TIMESTAMP(3))
                """, reservation, product, buyer, seller);
    }

    @AfterEach protected void cleanup() throws Exception {
        com.neighbortrade.support.GovernanceFixtureCleanup.casesForReservation(jdbc,reservation);
        adminSql("DROP TRIGGER IF EXISTS test_t4_sale_failure", "DROP TRIGGER IF EXISTS test_t4_completion_audit_failure",
                "DROP TRIGGER IF EXISTS test_t4_outbox_failure", "DROP TRIGGER IF EXISTS test_t4_review_audit_failure",
                "DROP TRIGGER IF EXISTS test_t4_review_task_failure", "DROP TRIGGER IF EXISTS test_t4_receipt_failure");
        for (long review : jdbc.queryForList("SELECT id FROM reviews WHERE reservation_id=?", Long.class, reservation)) {
            cleanNotices("REVIEW", review);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='REVIEW' AND business_id=?", review);
        }
        jdbc.update("DELETE FROM reviews WHERE reservation_id=?", reservation);
        for (long request : jdbc.queryForList("SELECT id FROM cancellation_requests WHERE reservation_id=?", Long.class, reservation)) {
            jdbc.update("DELETE FROM case_deadlines WHERE case_type='CANCELLATION_REQUEST' AND case_id=?", request);
            jdbc.update("UPDATE cancellation_requests SET notice_notification_id=NULL WHERE id=?", request);
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='CANCELLATION_REQUEST' AND business_id=?", request);
            jdbc.update("DELETE FROM cancellation_requests WHERE id=?", request);
            cleanNotices("CANCELLATION_REQUEST", request);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='CANCELLATION_REQUEST' AND business_id=?", request);
        }
        for (var row : arrangementRows.history(reservation)) {
            cleanNotices("TRADE_ARRANGEMENT", row.id());
            jdbc.update("DELETE FROM audit_logs WHERE business_type='TRADE_ARRANGEMENT' AND business_id=?", row.id());
        }
        jdbc.update("DELETE FROM trade_arrangements WHERE reservation_id=?", reservation);
        cleanNotices("RESERVATION", reservation);
        jdbc.update("DELETE FROM scheduled_tasks WHERE task_type='REVIEW_UNLOCK' AND business_id=?",reservation);
        jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='RESERVATION' AND business_id=?", reservation);
        jdbc.update("DELETE FROM audit_logs WHERE business_type='RESERVATION' AND business_id=?", reservation);
        jdbc.update("DELETE FROM reservation_snapshot_images WHERE snapshot_id IN (SELECT id FROM reservation_snapshots WHERE reservation_id=?)", reservation);
        jdbc.update("DELETE FROM reservation_snapshots WHERE reservation_id=?", reservation);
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

    protected long arrange() {
        var row = agreements.create(actor(buyer), reservation, proposal(0, "point", "notes"));
        agreements.confirm(actor(buyer), row.id()); agreements.confirm(actor(seller), row.id()); return row.id();
    }
    protected CreateTradeArrangementRequest proposal(int source, String place, String note) {
        return new CreateTradeArrangementRequest(source, "IN_PERSON", Instant.parse("2027-01-10T03:00:00Z"), place, null, "contact", "terms", note);
    }
    protected CompletionResponse complete() {
        if (arrangementRows.history(reservation).isEmpty()) arrange();
        String context = context(); completions.confirm(actor(buyer), reservation, context); return completions.confirm(actor(seller), reservation, context);
    }
    protected String context() { return completions.status(actor(buyer), reservation).confirmationContext(); }
    protected AuthenticatedUser actor(long id) { return new AuthenticatedUser(id, "completion", "Completion", Set.of("USER")); }
    protected String token(long id) { return "Bearer " + jwt.createAccessToken(id, Set.of("USER")); }
    protected String reservationStatus() { return jdbc.queryForObject("SELECT status FROM reservations WHERE id=?", String.class, reservation); }
    protected String productStatus() { return jdbc.queryForObject("SELECT listing_status FROM products WHERE id=?", String.class, product); }
    protected int count(String sql, long id) { return jdbc.queryForObject(sql, Integer.class, id); }
    protected int receiptCount() { return count("SELECT COUNT(*) FROM audit_logs WHERE business_type='RESERVATION' AND business_id=? AND action_type='RESERVATION_COMPLETION_CONFIRMED'", reservation); }
    protected void assertOccupied() { assertThat(jdbc.queryForObject("SELECT active_product_id FROM reservations WHERE id=?", Long.class, reservation)).isEqualTo(product); }
    protected void runDue() { for (int i = 0; i < 50; i++) if (!executor.runOne()) return; throw new AssertionError("Too many tasks"); }

    protected void adminSql(String... commands) throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("TEST_FLYWAY_DB_URL"), System.getenv("TEST_FLYWAY_DB_USERNAME"), System.getenv("TEST_FLYWAY_DB_PASSWORD")); Statement sql = connection.createStatement()) {
            for (String command : commands) sql.execute(command);
        }
    }
    protected List<Object> race(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2); CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Object> first = pool.submit(() -> { start.await(); try { return a.call(); } catch (com.neighbortrade.common.exception.ApiException e) { return e; } });
            Future<Object> second = pool.submit(() -> { start.await(); try { return b.call(); } catch (com.neighbortrade.common.exception.ApiException e) { return e; } });
            start.countDown(); return List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }
    protected long user() {
        long id = ids.nextId(); users.add(id);
        jdbc.update("INSERT INTO users(id,username,email,password_hash,display_name,status) VALUES (?,?,?,'fixture-hash','Completion tester','ACTIVE')", id, "t4_" + id, "t4_" + id + "@example.com");
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,1)", id); return id;
    }
    protected void cleanNotices(String type, long id) {
        for (long notice : jdbc.queryForList("SELECT id FROM notifications WHERE business_type=? AND business_id=?", Long.class, type, id)) {
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='NOTIFICATION' AND business_id=?", notice);
            jdbc.update("DELETE FROM notification_delivery_attempts WHERE notification_id=?", notice);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='NOTIFICATION' AND business_id=?", notice);
            jdbc.update("DELETE FROM notifications WHERE id=?", notice);
        }
    }
}

package com.neighbortrade.module.reservation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.service.NotificationService;
import com.neighbortrade.module.notification.service.ScheduledTaskExecutor;
import com.neighbortrade.module.product.dto.UpdateProductRequest;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.service.LocalProductImageStorage;
import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.module.product.service.ProductLifecycleService;
import com.neighbortrade.module.product.service.ProductManagementService;
import com.neighbortrade.module.reservation.service.ReservationService;
import com.neighbortrade.module.reservation.service.ReservationSnapshotCleanupService;
import com.neighbortrade.security.jwt.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ReservationIntegrationTest.StorageConfig.class)
class ReservationIntegrationTest {

    private static final Path IMAGE_ROOT = createImageRoot();

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private SnowflakeIdGenerator idGenerator;
    @Autowired
    private ReservationService reservationService;
    @Autowired
    private ScheduledTaskExecutor taskExecutor;
    @Autowired
    private NotificationService notificationService;
    @Autowired
    private ScheduledTaskRepository taskRepository;
    @Autowired
    private ProductLifecycleService productLifecycleService;
    @Autowired
    private ProductManagementService productManagementService;
    @Autowired
    private FaultInjectingImageStorage faultStorage;
    @Autowired
    private ReservationSnapshotCleanupService snapshotCleanupService;

    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> categoryIds = new ArrayList<>();

    @DynamicPropertySource
    static void imageRoot(DynamicPropertyRegistry registry) {
        registry.add("neighbortrade.storage.image-root", IMAGE_ROOT::toString);
        // Keep the real 1205 integration test bounded in time. This is a
        // session setting, not a schema or business-rule change.
        registry.add("spring.datasource.hikari.connection-init-sql",
                () -> "SET SESSION innodb_lock_wait_timeout = 1, time_zone = '+00:00'");
    }

    @BeforeEach
    void resetFaultStorage() {
        faultStorage.reset();
    }

    @AfterEach
    void cleanUp() {
        faultStorage.reset();
        jdbcTemplate.update("""
                DELETE FROM scheduled_tasks
                WHERE task_type IN ('RESERVATION_RESPONSE_TIMEOUT','SEND_NOTIFICATION')
                   OR idempotency_key LIKE 'test-%'
                """);
        for (Long productId : productIds) {
            jdbcTemplate.update("""
                    DELETE FROM scheduled_tasks
                    WHERE business_type IN ('RESERVATION','NOTIFICATION')
                      AND (business_id IN (SELECT id FROM reservations WHERE product_id = ?)
                           OR business_id IN (SELECT id FROM notifications WHERE business_id IN
                               (SELECT id FROM reservations WHERE product_id = ?)))
                    """, productId, productId);
            jdbcTemplate.update("""
                    DELETE FROM notification_delivery_attempts
                    WHERE notification_id IN (
                        SELECT id FROM notifications
                        WHERE business_id IN (SELECT id FROM reservations WHERE product_id = ?)
                    )
                    """, productId);
            jdbcTemplate.update("""
                    DELETE FROM notifications
                    WHERE business_id IN (SELECT id FROM reservations WHERE product_id = ?)
                    """, productId);
            jdbcTemplate.update("""
                    DELETE FROM audit_logs
                    WHERE business_type = 'RESERVATION'
                      AND business_id IN (SELECT id FROM reservations WHERE product_id = ?)
                    """, productId);
            jdbcTemplate.update("""
                    DELETE FROM reservation_snapshot_images
                    WHERE snapshot_id IN (SELECT id FROM reservation_snapshots WHERE reservation_id IN
                        (SELECT id FROM reservations WHERE product_id = ?))
                    """, productId);
            jdbcTemplate.update("""
                    DELETE FROM reservation_snapshots
                    WHERE reservation_id IN (SELECT id FROM reservations WHERE product_id = ?)
                    """, productId);
            jdbcTemplate.update("DELETE FROM reservations WHERE product_id = ?", productId);
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id = ?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", productId);
        }
        for (Long categoryId : categoryIds) {
            jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
        }
        for (Long userId : userIds) {
            jdbcTemplate.update("DELETE FROM audit_logs WHERE actor_id = ?", userId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM account_sessions WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        productIds.clear();
        userIds.clear();
        categoryIds.clear();
    }

    @Test
    void createReservationPersistsStateSnapshotImagesAndTasks() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "Snapshotted product", true, true, true);
        long imageId = image(product.id, "source/create.png");

        MvcResult result = create(buyer.token, product.id, "I would like this");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(result).path("data");
        long reservationId = data.path("summary").path("id").asLong();

        assertThat(data.path("summary").path("status").asText()).isEqualTo("PENDING");
        assertThat(data.path("summary").path("buyerId").asLong()).isEqualTo(buyer.id);
        assertThat(data.path("summary").path("sellerId").asLong()).isEqualTo(seller.id);
        assertThat(data.path("summary").path("productTitle").asText()).isEqualTo("Snapshotted product");
        assertThat(data.path("snapshot").path("title").asText()).isEqualTo("Snapshotted product");
        assertThat(data.path("snapshot").path("sellerId").asLong()).isEqualTo(seller.id);
        assertThat(data.path("snapshot").path("description").asText()).contains("Snapshot description");
        assertThat(data.path("snapshot").path("images")).hasSize(1);
        assertThat(data.path("snapshot").path("images").get(0).path("mimeType").asText())
                .isEqualTo("image/png");

        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_snapshots WHERE reservation_id = ?
                """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = ?
                """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM notifications WHERE business_id = ? AND delivery_status = 'PENDING'
                """, Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM scheduled_tasks
                WHERE business_type = 'RESERVATION' AND business_id = ?
                  AND idempotency_key = ?
                """, Integer.class, reservationId, "reservation-timeout:" + reservationId))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT id FROM reservations WHERE id = ?
                """, Long.class, reservationId)).isEqualTo(reservationId);

        String snapshotKey = jdbcTemplate.queryForObject("""
                SELECT si.object_key FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = ?
                """, String.class, reservationId);
        assertThat(Files.exists(IMAGE_ROOT.resolve(snapshotKey))).isTrue();
        assertThat(imageId).isPositive();

        // Product snapshot is independent of the live product.
        jdbcTemplate.update("UPDATE products SET title='changed later' WHERE id=?", product.id);
        JsonNode reread = json(mockMvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + buyer.token))
                .andExpect(status().isOk()).andReturn()).path("data");
        assertThat(reread.path("snapshot").path("title").asText()).isEqualTo("Snapshotted product");
    }

    @Test
    void cannotReserveOwnProduct() throws Exception {
        User seller = user("seller");
        Product product = product(seller.id, "Own product", true, true, true);
        image(product.id, "source/own.png");

        MvcResult result = create(seller.token, product.id, "self");
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(json(result).path("code").asText()).isEqualTo("RESERVATION_SELF_NOT_ALLOWED");
    }

    @Test
    void cannotReserveUnlistedOrUnapprovedProduct() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product draft = product(seller.id, "Draft", true, false, true);
        Product pending = product(seller.id, "Pending audit", false, true, true);
        image(draft.id, "source/draft.png");
        image(pending.id, "source/pending.png");

        assertThat(create(buyer.token, draft.id, "draft").getResponse().getStatus()).isEqualTo(409);
        assertThat(create(buyer.token, pending.id, "pending").getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void secondActiveReservationIsRejected() throws Exception {
        User seller = user("seller");
        User buyer1 = user("buyer1");
        User buyer2 = user("buyer2");
        Product product = product(seller.id, "One active slot", true, true, true);
        image(product.id, "source/slot.png");

        assertThat(create(buyer1.token, product.id, "first").getResponse().getStatus()).isEqualTo(200);
        assertThat(create(buyer2.token, product.id, "second").getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservations WHERE product_id = ?
                """, Integer.class, product.id)).isEqualTo(1);
    }

    @Test
    void sellerCanAcceptAndProductRemainsOccupied() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "Accept me", true, true, true);
        image(product.id, "source/accept.png");
        assertThat(create(buyer.token, product.id, "please").getResponse().getStatus()).isEqualTo(200);
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);

        MvcResult result = mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/accept")
                        .header("Authorization", "Bearer " + seller.token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "accepted"))))
                .andExpect(status().isOk()).andReturn();
        JsonNode data = json(result).path("data");
        assertThat(data.path("summary").path("status").asText()).isEqualTo("ACCEPTED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT status FROM reservations WHERE id=?
                """, String.class, reservationId)).isEqualTo("ACCEPTED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT active_product_id FROM reservations WHERE id=?
                """, Long.class, reservationId)).isEqualTo(product.id);
    }

    @Test
    void sellerCanRejectAndProductIsReleased() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "Reject me", true, true, true);
        image(product.id, "source/reject.png");
        create(buyer.token, product.id, "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);

        MvcResult result = mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/reject")
                        .header("Authorization", "Bearer " + seller.token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "not suitable"))))
                .andExpect(status().isOk()).andReturn();
        assertThat(json(result).path("data").path("summary").path("status").asText())
                .isEqualTo("REJECTED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT active_product_id FROM reservations WHERE id=?
                """, Long.class, reservationId)).isNull();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT closed_at IS NOT NULL FROM reservations WHERE id=?
                """, Boolean.class, reservationId)).isTrue();
    }

    @Test
    void buyerCanWithdrawPendingButNotAnotherBuyersReservation() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        User other = user("other");
        Product product = product(seller.id, "Withdraw me", true, true, true);
        image(product.id, "source/withdraw.png");
        create(buyer.token, product.id, "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);

        assertThat(mockMvc.perform(post("/api/reservations/" + reservationId + "/withdraw")
                        .header("Authorization", "Bearer " + other.token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "not mine"))))
                .andExpect(status().isForbidden()).andReturn().getResponse().getStatus())
                .isEqualTo(403);

        MvcResult result = mockMvc.perform(post("/api/reservations/" + reservationId + "/withdraw")
                        .header("Authorization", "Bearer " + buyer.token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "changed mind"))))
                .andExpect(status().isOk()).andReturn();
        assertThat(json(result).path("data").path("summary").path("status").asText())
                .isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT active_product_id FROM reservations WHERE id=?
                """, Long.class, reservationId)).isNull();
    }

    @Test
    void otherSellerCannotAcceptOrReject() throws Exception {
        User seller = user("seller");
        User otherSeller = user("other-seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "Protected", true, true, true);
        image(product.id, "source/protected.png");
        create(buyer.token, product.id, "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);

        assertThat(mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/accept")
                        .header("Authorization", "Bearer " + otherSeller.token))
                .andExpect(status().isForbidden()).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("PENDING");
    }

    @Test
    void timeoutExpiresPendingAndDoesNotExpireAccepted() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "Timeout me", true, true, true);
        image(product.id, "source/timeout.png");
        create(buyer.token, product.id, "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);
        jdbcTemplate.update("""
                UPDATE reservations
                SET created_at = UTC_TIMESTAMP(3) - INTERVAL 2 SECOND,
                    respond_by_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                WHERE id=?
                """, reservationId);

        reservationService.expireFromTask(reservationId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("EXPIRED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT active_product_id FROM reservations WHERE id=?", Long.class, reservationId))
                .isNull();

        Product acceptedProduct = product(seller.id, "Already accepted", true, true, true);
        image(acceptedProduct.id, "source/accepted.png");
        create(buyer.token, acceptedProduct.id, "please");
        long acceptedId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, acceptedProduct.id);
        mockMvc.perform(post("/api/seller/reservations/" + acceptedId + "/accept")
                        .header("Authorization", "Bearer " + seller.token))
                .andExpect(status().isOk());
        jdbcTemplate.update("""
                UPDATE reservations
                SET created_at = UTC_TIMESTAMP(3) - INTERVAL 2 SECOND,
                    respond_by_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                WHERE id=?
                """, acceptedId);
        reservationService.expireFromTask(acceptedId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, acceptedId))
                .isEqualTo("ACCEPTED");
    }

    @Test
    void snapshotImageSurvivesSourceProductImageDeletion() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "Image retention", true, true, true);
        image(product.id, "source/retained.png");
        create(buyer.token, product.id, "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);
        String sourceKey = jdbcTemplate.queryForObject(
                "SELECT object_key FROM product_images WHERE product_id=?", String.class, product.id);
        String snapshotKey = jdbcTemplate.queryForObject("""
                SELECT si.object_key FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = ?
                """, String.class, reservationId);
        byte[] snapshotBytes = Files.readAllBytes(IMAGE_ROOT.resolve(snapshotKey));

        jdbcTemplate.update("DELETE FROM product_images WHERE product_id=?", product.id);
        Files.deleteIfExists(IMAGE_ROOT.resolve(sourceKey));

        assertThat(Files.exists(IMAGE_ROOT.resolve(snapshotKey))).isTrue();
        assertThat(Files.readAllBytes(IMAGE_ROOT.resolve(snapshotKey))).isEqualTo(snapshotBytes);
    }

    @Test
    void buyerCannotWithdrawAfterSellerAccepted() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id, "No late withdraw", true, true, true);
        image(product.id, "source/late.png");
        create(buyer.token, product.id, "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id);
        mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/accept")
                        .header("Authorization", "Bearer " + seller.token))
                .andExpect(status().isOk());

        assertThat(mockMvc.perform(post("/api/reservations/" + reservationId + "/withdraw")
                        .header("Authorization", "Bearer " + buyer.token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "late"))))
                .andExpect(status().isConflict()).andReturn().getResponse().getStatus())
                .isEqualTo(409);
    }

    @Test
void detailAndMyReservationsRespectParticipantAccess() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        User stranger = user("stranger");
        Product product = product(seller.id(), "Access check", true, true, true);
        image(product.id(), "source/access.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());

        mockMvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + buyer.token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + stranger.token))
                .andExpect(status().isNotFound());

        JsonNode mine = json(mockMvc.perform(get("/api/my/reservations?role=BUYER")
                        .header("Authorization", "Bearer " + buyer.token))
                .andExpect(status().isOk()).andReturn()).path("data");
        assertThat(mine.path("totalElements").asLong()).isEqualTo(1);
        assertThat(mine.path("content").get(0).path("id").asLong()).isEqualTo(reservationId);
    }

    @Test
    void snapshotImageContentIsProtectedAndSurvivesSourceDeletion() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        User stranger = user("stranger");
        User admin = admin();
        Product product = product(seller.id(), "Snapshot content", true, true, true);
        image(product.id(), "source/content.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        long imageId = jdbcTemplate.queryForObject("""
                SELECT si.id FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = ?
                """, Long.class, reservationId);
        String snapshotKey = jdbcTemplate.queryForObject(
                "SELECT object_key FROM reservation_snapshot_images WHERE id=?",
                String.class, imageId);

        JsonNode detail = json(mockMvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk()).andReturn()).path("data");
        String imageUrl = detail.path("snapshot").path("images").get(0).path("url").asText();
        assertThat(imageUrl).isEqualTo(
                "/api/reservations/" + reservationId + "/snapshot-images/" + imageId + "/content");

        MvcResult buyerImage = mockMvc.perform(get(imageUrl)
                        .header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk()).andReturn();
        assertThat(buyerImage.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(buyerImage.getResponse().getHeader("Cache-Control"))
                .contains("private").contains("no-store");
        assertThat(buyerImage.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(buyerImage.getResponse().getContentAsByteArray()).isEqualTo(pngBytes());

        mockMvc.perform(get(imageUrl).header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get(imageUrl).header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get(imageUrl).header("Authorization", "Bearer " + stranger.token()))
                .andExpect(status().isNotFound());

        Product otherProduct = product(seller.id(), "Other snapshot", true, true, true);
        image(otherProduct.id(), "source/other-content.png");
        create(buyer.token(), otherProduct.id(), "other");
        long otherImageId = jdbcTemplate.queryForObject("""
                SELECT si.id FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = (SELECT id FROM reservations WHERE product_id=?)
                """, Long.class, otherProduct.id());
        mockMvc.perform(get("/api/reservations/" + reservationId + "/snapshot-images/"
                        + otherImageId + "/content")
                        .header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isNotFound());

        Files.deleteIfExists(IMAGE_ROOT.resolve("source/content.png"));
        jdbcTemplate.update("DELETE FROM product_images WHERE product_id=?", product.id());
        mockMvc.perform(get(imageUrl).header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk());

        Files.deleteIfExists(IMAGE_ROOT.resolve(snapshotKey));
        MvcResult missing = mockMvc.perform(get(imageUrl)
                        .header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isNotFound()).andReturn();
        assertThat(missing.getResponse().getContentAsString())
                .doesNotContain(IMAGE_ROOT.toString());
    }

    @Test
    void usersCanReadOnlyTheirOwnNotifications() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        User stranger = user("stranger");
        Product product = product(seller.id(), "Notifications", true, true, true);
        image(product.id(), "source/notifications.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/accept")
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());

        JsonNode sellerPage = notifications(seller.token, "");
        JsonNode buyerPage = notifications(buyer.token, "");
        JsonNode strangerPage = notifications(stranger.token, "");
        assertThat(sellerPage.path("totalElements").asLong()).isEqualTo(1);
        assertThat(buyerPage.path("totalElements").asLong()).isEqualTo(1);
        assertThat(strangerPage.path("totalElements").asLong()).isZero();
        assertThat(sellerPage.path("content").get(0).path("id").asLong())
                .isNotEqualTo(buyerPage.path("content").get(0).path("id").asLong());
        assertThat(sellerPage.path("content").get(0).path("deliveryStatus").asText())
                .isEqualTo("PENDING");
        assertThat(buyerPage.path("content").get(0).path("deliveryStatus").asText())
                .isEqualTo("PENDING");
    }

    @Test
    void notificationQuerySupportsPaginationAndStatusFilter() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product first = product(seller.id(), "Notification one", true, true, true);
        Product second = product(seller.id(), "Notification two", true, true, true);
        Product third = product(seller.id(), "Notification three", true, true, true);
        image(first.id(), "source/notify-one.png");
        image(second.id(), "source/notify-two.png");
        image(third.id(), "source/notify-three.png");
        create(buyer.token(), first.id(), "one");
        create(buyer.token(), second.id(), "two");
        create(buyer.token(), third.id(), "three");

        JsonNode page0 = notifications(seller.token, "?page=0&size=2");
        assertThat(page0.path("totalElements").asLong()).isEqualTo(3);
        assertThat(page0.path("content").size()).isEqualTo(2);
        JsonNode page1 = notifications(seller.token, "?page=1&size=2");
        assertThat(page1.path("content").size()).isEqualTo(1);

        long notificationId = page0.path("content").get(0).path("id").asLong();
        notificationService.send(notificationId);
        JsonNode sent = notifications(seller.token, "?status=SENT");
        assertThat(sent.path("totalElements").asLong()).isEqualTo(1);
        assertThat(sent.path("content").get(0).path("deliveryStatus").asText()).isEqualTo("SENT");
        JsonNode pending = notifications(seller.token, "?status=PENDING");
        assertThat(pending.path("totalElements").asLong()).isEqualTo(2);

        assertThat(mockMvc.perform(get("/api/my/notifications?size=101")
                        .header("Authorization", "Bearer " + seller.token))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getStatus())
                .isEqualTo(400);
    }

    @Test
    void notificationQueryRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/my/notifications"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sellerActionAfterDeadlineExpiresInsteadOfAcceptingOrRejecting() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Deadline action", true, true, true);
        image(product.id(), "source/deadline-action.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        jdbcTemplate.update("""
                UPDATE reservations
                SET created_at = UTC_TIMESTAMP(3) - INTERVAL 2 SECOND,
                    respond_by_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                WHERE id=?
                """, reservationId);

        mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/accept")
                        .header("Authorization", "Bearer " + seller.token))
                .andExpect(status().isConflict());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("EXPIRED");
    }

    @Test
    void timeoutTaskExpiresPendingAndIsIdempotent() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Task timeout", true, true, true);
        image(product.id(), "source/task-timeout.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        jdbcTemplate.update("""
                UPDATE reservations
                SET created_at = UTC_TIMESTAMP(3) - INTERVAL 2 SECOND,
                    respond_by_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                WHERE id=?
                """, reservationId);
        makeReservationTasksDue(reservationId);

        runAllDueTasks();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("EXPIRED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT status FROM scheduled_tasks WHERE idempotency_key=?
                """, String.class, "reservation-timeout:" + reservationId)).isEqualTo("SUCCEEDED");

        runAllDueTasks();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("EXPIRED");
    }

    @Test
    void timeoutTaskDoesNotOverwriteAcceptedOrOtherTerminalState() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Accepted wins", true, true, true);
        image(product.id(), "source/accepted-win.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        mockMvc.perform(post("/api/seller/reservations/" + reservationId + "/accept")
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());
        jdbcTemplate.update("""
                UPDATE reservations
                SET created_at = UTC_TIMESTAMP(3) - INTERVAL 2 SECOND,
                    respond_by_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                WHERE id=?
                """, reservationId);
        makeReservationTasksDue(reservationId);

        reservationService.expireFromTask(reservationId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("ACCEPTED");
    }

    @Test
    void notificationOutboxIsIdempotentAndRecordsDeliveryAttempt() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Notification", true, true, true);
        image(product.id(), "source/notification.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        long notificationId = jdbcTemplate.queryForObject("""
                SELECT id FROM notifications WHERE business_id=? AND notification_type='RESERVATION_CREATED'
                """, Long.class, reservationId);
        makeReservationTasksDue(reservationId);

        runAllDueTasks();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT delivery_status FROM notifications WHERE id=?", String.class, notificationId))
                .isEqualTo("SENT");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification_delivery_attempts WHERE notification_id=?",
                Integer.class, notificationId)).isEqualTo(1);

        notificationService.send(notificationId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification_delivery_attempts WHERE notification_id=?",
                Integer.class, notificationId)).isEqualTo(1);
    }

    @Test
    void notificationSentAndDeliveryAttemptAreAtomicOnDatabaseFailure() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Atomic notification", true, true, true);
        image(product.id(), "source/atomic-notification.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        long notificationId = jdbcTemplate.queryForObject("""
                SELECT id FROM notifications
                WHERE business_id=? AND notification_type='RESERVATION_CREATED'
                """, Long.class, reservationId);
        String taskKey = "send-notification:" + notificationId;
        long taskId = jdbcTemplate.queryForObject(
                "SELECT id FROM scheduled_tasks WHERE idempotency_key=?",
                Long.class, taskKey);

        try {
            createNotificationAttemptFailureTrigger(notificationId);
            jdbcTemplate.update("""
                    UPDATE scheduled_tasks
                    SET scheduled_at = UTC_TIMESTAMP(3)
                    WHERE id=?
                    """, taskId);

            assertThat(taskExecutor.runOne()).isTrue();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT delivery_status FROM notifications WHERE id=?",
                    String.class, notificationId)).isEqualTo("PENDING");
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM notification_delivery_attempts
                    WHERE notification_id=? AND status='SUCCESS'
                    """, Integer.class, notificationId)).isZero();
            ScheduledTaskRepository.TaskRow failed = taskRepository.findById(taskId).orElseThrow();
            assertThat(failed.status()).isEqualTo("PENDING");
            assertThat(failed.attemptCount()).isEqualTo(1);

            dropNotificationAttemptFailureTrigger();
            jdbcTemplate.update("""
                    UPDATE scheduled_tasks SET scheduled_at = UTC_TIMESTAMP(3)
                    WHERE id=?
                    """, failed.id());
            assertThat(taskExecutor.runOne()).isTrue();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT delivery_status FROM notifications WHERE id=?",
                    String.class, notificationId)).isEqualTo("SENT");
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM notification_delivery_attempts
                    WHERE notification_id=? AND status='SUCCESS'
                    """, Integer.class, notificationId)).isEqualTo(1);

            notificationService.send(notificationId);
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM notification_delivery_attempts
                    WHERE notification_id=? AND status='SUCCESS'
                    """, Integer.class, notificationId)).isEqualTo(1);
        } finally {
            dropNotificationAttemptFailureTrigger();
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE id=?", taskId);
        }
    }

    @Test
    void notificationFailureLeavesTaskRetryableAndDoesNotRollbackReservation() throws Exception {
        long missingNotificationId = idGenerator.nextId();
        String key = "test-notification-failure:" + UUID.randomUUID();
        long taskId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                missingNotificationId, LocalDateTime.now(ZoneOffset.UTC), key);

        assertThat(taskExecutor.runOne()).isTrue();
        ScheduledTaskRepository.TaskRow task = taskRepository.findById(taskId).orElseThrow();
        assertThat(task.status()).isEqualTo("PENDING");
        assertThat(task.attemptCount()).isEqualTo(1);
        assertThat(task.lastError()).contains("Notification not found");

        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE idempotency_key=?", key);
        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE id=?", taskId);
    }

    @Test
    void notificationDeliveryFailureDoesNotRollbackCommittedReservation() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Outbox failure", true, true, true);
        image(product.id(), "source/outbox-failure.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        String key = "test-delivery-failure:" + UUID.randomUUID();
        taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), key);
        try {
            runAllDueTasks();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                    .isEqualTo("PENDING");
        } finally {
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE idempotency_key=?", key);
        }
    }

    @Test
    void expiredLeaseCanBeReclaimedByAnotherWorker() throws Exception {
        String key = "test-lease:" + UUID.randomUUID();
        long taskId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), key);
        try {
            ScheduledTaskRepository.ClaimedTask first = taskRepository
                    .claimDue("test-worker-1", 60).orElseThrow();
            assertThat(first.id()).isEqualTo(taskId);
            jdbcTemplate.update("""
                    UPDATE scheduled_tasks SET lease_expires_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                    WHERE id=?
                    """, taskId);
            ScheduledTaskRepository.ClaimedTask second = taskRepository
                    .claimDue("test-worker-2", 60).orElseThrow();
            assertThat(second.id()).isEqualTo(taskId);
            assertThat(second.attemptCount()).isEqualTo(2);
        } finally {
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE idempotency_key=?", key);
        }
    }

    @Test
    void snapshotCopyFailureDoesNotCreateReservation() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Broken image source", true, true, true);
        jdbcTemplate.update("""
                INSERT INTO product_images
                    (id, product_id, storage_provider, bucket_name, object_key,
                     original_filename, mime_type, file_size_bytes, width_px, height_px,
                     sort_order, is_cover)
                VALUES (?, ?, 'LOCAL', NULL, ?, 'missing.png', 'image/png', 70, 10, 10, 0, 1)
                """, idGenerator.nextId(), product.id(), "source/missing-" + UUID.randomUUID() + ".png");

        assertThatThrownBy(() -> reservationService.create(actor(buyer.id()), product.id(), "broken"))
                .isInstanceOf(ApiException.class);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE product_id=?", Integer.class, product.id()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservation_snapshots WHERE product_id=?", Integer.class, product.id()))
                .isZero();
    }

    @Test
    void duplicateActiveReservationAfterSnapshotCopyCleansOnlyTheFailedReservationFiles() throws Exception {
        User seller = user("seller");
        User buyer1 = user("buyer1");
        User buyer2 = user("buyer2");
        Product product = product(seller.id(), "Rollback images", true, true, true);
        image(product.id(), "source/rollback.png");
        long before = countSnapshotFiles();
        reservationService.create(actor(buyer1.id()), product.id(), "first");
        long afterFirst = countSnapshotFiles();
        assertThat(afterFirst).isEqualTo(before + 1);

        assertThatThrownBy(() -> reservationService.create(actor(buyer2.id()), product.id(), "second"))
                .isInstanceOf(ApiException.class);
        assertThat(countSnapshotFiles()).isEqualTo(afterFirst);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservation_snapshots WHERE product_id=?", Integer.class, product.id()))
                .isEqualTo(1);
    }

    @Test
    void twoBuyersConcurrentlyCreateOnlyOneReservation() throws Exception {
        User seller = user("seller");
        User buyer1 = user("buyer1");
        User buyer2 = user("buyer2");
        Product product = product(seller.id(), "Concurrent create", true, true, true);
        image(product.id(), "source/concurrent-create.png");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> f1 = pool.submit(() -> attemptCreate(start, buyer1, product));
            Future<Boolean> f2 = pool.submit(() -> attemptCreate(start, buyer2, product));
            start.countDown();
            int successes = (f1.get(15, TimeUnit.SECONDS) ? 1 : 0)
                    + (f2.get(15, TimeUnit.SECONDS) ? 1 : 0);
            assertThat(successes).isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM reservations WHERE product_id=?", Integer.class, product.id()))
                    .isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM reservation_snapshots WHERE product_id=?", Integer.class, product.id()))
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void createAndDelistRaceLeavesOneConsistentOutcome() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Create vs delist", true, true, true);
        image(product.id(), "source/create-delist.png");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> createFuture = pool.submit(() -> {
                start.await();
                try {
                    reservationService.create(actor(buyer.id()), product.id(), "race");
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            Future<Boolean> delistFuture = pool.submit(() -> {
                start.await();
                try {
                    productLifecycleService.delist(actor(seller.id()), product.id());
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            start.countDown();
            boolean created = createFuture.get(15, TimeUnit.SECONDS);
            boolean delisted = delistFuture.get(15, TimeUnit.SECONDS);
            assertThat(created ^ delisted).isTrue();
            long reservations = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM reservations WHERE product_id=?", Long.class, product.id());
            String listing = jdbcTemplate.queryForObject(
                    "SELECT listing_status FROM products WHERE id=?", String.class, product.id());
            if (reservations == 1) {
                assertThat(listing).isEqualTo("LISTED");
            } else {
                assertThat(listing).isEqualTo("DELISTED");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void createAndProductEditRaceKeepsAValidProductState() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Create vs edit", false, false, true);
        image(product.id(), "source/create-edit.png");
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT category_id FROM products WHERE id=?", Long.class, product.id());
        Instant expected = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM products WHERE id=?", LocalDateTime.class, product.id())
                .toInstant(ZoneOffset.UTC);
        UpdateProductRequest edit = new UpdateProductRequest(
                categoryId, "edited title", "edited description", new java.math.BigDecimal("19.99"),
                ConditionCode.GOOD, null, null, null, "310000", "310100", "310101",
                "Shanghai", expected);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> createFuture = pool.submit(() -> {
                start.await();
                try {
                    reservationService.create(actor(buyer.id()), product.id(), "race");
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            Future<Boolean> editFuture = pool.submit(() -> {
                start.await();
                try {
                    productManagementService.update(actor(seller.id()), product.id(), edit);
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            start.countDown();
            boolean created = createFuture.get(15, TimeUnit.SECONDS);
            editFuture.get(15, TimeUnit.SECONDS);
            assertThat(created).isFalse();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM reservations WHERE product_id=?", Long.class, product.id()))
                    .isZero();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT title FROM products WHERE id=?", String.class, product.id()))
                    .isIn("Create vs edit", "edited title");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void taskFailureReachesDeadAfterMaxAttempts() throws Exception {
        String key = "test-dead:" + UUID.randomUUID();
        long taskId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), key);
        jdbcTemplate.update("""
                UPDATE scheduled_tasks SET max_attempts=1, attempt_count=0,
                    scheduled_at=UTC_TIMESTAMP(3) WHERE id=?
                """, taskId);
        try {
            assertThat(taskExecutor.runOne()).isTrue();
            ScheduledTaskRepository.TaskRow task = taskRepository.findById(taskId).orElseThrow();
            assertThat(task.status()).isEqualTo("DEAD");
            assertThat(task.attemptCount()).isEqualTo(1);
            assertThat(task.lastError()).contains("Notification not found");
        } finally {
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE id=?", taskId);
        }
    }

    @Test
    void acceptAndTimeoutRaceNeverProducesBothOutcomes() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Accept vs timeout", true, true, true);
        image(product.id(), "source/accept-timeout.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        jdbcTemplate.update("""
                UPDATE reservations
                SET created_at = UTC_TIMESTAMP(3) - INTERVAL 2 SECOND,
                    respond_by_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                WHERE id=?
                """, reservationId);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> accept = pool.submit(() -> {
                start.await();
                try {
                    reservationService.accept(actor(seller.id()), reservationId, "accept");
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            Future<Boolean> timeout = pool.submit(() -> {
                start.await();
                try {
                    reservationService.expireFromTask(reservationId);
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            start.countDown();
            accept.get(15, TimeUnit.SECONDS);
            timeout.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId);
        assertThat(status).isIn("ACCEPTED", "EXPIRED");
        if ("ACCEPTED".equals(status)) {
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT accepted_at IS NOT NULL FROM reservations WHERE id=?",
                    Boolean.class, reservationId)).isTrue();
        } else {
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT accepted_at FROM reservations WHERE id=?",
                    LocalDateTime.class, reservationId)).isNull();
        }
    }

    @Test
    void withdrawAndAcceptRaceNeverProducesBothOutcomes() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Withdraw vs accept", true, true, true);
        image(product.id(), "source/withdraw-accept.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> withdraw = pool.submit(() -> {
                start.await();
                try {
                    reservationService.withdraw(actor(buyer.id()), reservationId, "race withdraw");
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            Future<Boolean> accept = pool.submit(() -> {
                start.await();
                try {
                    reservationService.accept(actor(seller.id()), reservationId, "race accept");
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            });
            start.countDown();
            withdraw.get(15, TimeUnit.SECONDS);
            accept.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId);
        assertThat(status).isIn("CANCELLED", "ACCEPTED");
    }

    @Test
    void snapshotStoreFailureBeforePublishDoesNotLeaveCompensationArtifacts() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Pre-publish failure", true, true, true);
        image(product.id(), "source/pre-publish.png");
        faultStorage.failBeforeStore();

        assertThatThrownBy(() -> reservationService.create(actor(buyer.id()), product.id(), "fail"))
                .isInstanceOf(ApiException.class);
        assertThat(faultStorage.storedKeys()).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE product_id=?", Integer.class, product.id()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservation_snapshot_images WHERE object_key LIKE ?",
                Integer.class, "reservation-snapshots/%")).isZero();
    }

    @Test
    void snapshotStoreFailureAfterPublishStillRegistersCompensationKey() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Post-publish failure", true, true, true);
        image(product.id(), "source/post-publish.png");
        faultStorage.failAfterStore();

        assertThatThrownBy(() -> reservationService.create(actor(buyer.id()), product.id(), "fail"))
                .isInstanceOf(ApiException.class);
        assertThat(faultStorage.storedKeys()).hasSize(1);
        String key = faultStorage.storedKeys().get(0);
        assertThat(Files.exists(IMAGE_ROOT.resolve(key))).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE product_id=?", Integer.class, product.id()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservation_snapshot_images WHERE object_key = ?",
                Integer.class, key)).isZero();
    }

    @Test
    void committedSnapshotIsNotRemovedByCompensationAndMissingObjectIsSafe() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Committed snapshot", true, true, true);
        image(product.id(), "source/committed.png");
        reservationService.create(actor(buyer.id()), product.id(), "first");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());
        String key = jdbcTemplate.queryForObject("""
                SELECT si.object_key FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = ?
                """, String.class, reservationId);

        snapshotCleanupService.cleanupIfUnreferenced(List.of(key));
        assertThat(Files.exists(IMAGE_ROOT.resolve(key))).isTrue();
        snapshotCleanupService.cleanupIfUnreferenced(List.of(
                "reservation-snapshots/missing/" + UUID.randomUUID() + ".png"));
    }

    @Test
    void realDatabaseFailureAfterSnapshotImagesRollsBackAndCleansCopiedFiles() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product firstProduct = product(seller.id(), "Committed before trigger", true, true, true);
        image(firstProduct.id(), "source/before-trigger.png");
        reservationService.create(actor(buyer.id()), firstProduct.id(), "first");
        long firstReservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, firstProduct.id());
        String firstKey = jdbcTemplate.queryForObject("""
                SELECT si.object_key FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.reservation_id = ?
                """, String.class, firstReservationId);
        byte[] firstBytes = Files.readAllBytes(IMAGE_ROOT.resolve(firstKey));

        Product secondProduct = product(seller.id(), "Rollback after trigger", true, true, true);
        image(secondProduct.id(), "source/trigger.png");
        faultStorage.clearStoredKeys();

        createReservationFailureTrigger();
        Throwable failure;
        try {
            failure = org.assertj.core.api.Assertions.catchThrowable(() ->
                    reservationService.create(actor(buyer.id()), secondProduct.id(), "must fail"));
            assertThat(failure).isInstanceOf(RuntimeException.class);
        } finally {
            dropReservationFailureTrigger();
        }

        assertThat(faultStorage.storedKeys()).hasSize(1);
        String secondKey = faultStorage.storedKeys().get(0);
        long actualReservationId = reservationIdFromTriggerFailure(failure);
        long objectKeyReservationId = reservationIdFromSnapshotKey(secondKey);
        assertThat(objectKeyReservationId).isPositive();
        assertThat(objectKeyReservationId).isEqualTo(actualReservationId);
        assertThat(Files.exists(IMAGE_ROOT.resolve(secondKey))).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE product_id=?", Integer.class, secondProduct.id()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservation_snapshots WHERE product_id=?", Integer.class, secondProduct.id()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_snapshot_images
                WHERE object_key = ?
                """, Integer.class, secondKey)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM notifications
                WHERE business_type = 'RESERVATION'
                  AND business_id = ?
                """, Integer.class, objectKeyReservationId)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM scheduled_tasks
                WHERE business_type = 'RESERVATION'
                  AND business_id = ?
                """, Integer.class, objectKeyReservationId)).isZero();
        assertThat(Files.exists(IMAGE_ROOT.resolve(firstKey))).isTrue();
        assertThat(Files.readAllBytes(IMAGE_ROOT.resolve(firstKey))).isEqualTo(firstBytes);
    }

    @Test
    void oldWorkerCannotOverwriteNewWorkersLeaseOrResult() throws Exception {
        String key = "test-old-worker:" + UUID.randomUUID();
        long taskId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), key);
        try {
            ScheduledTaskRepository.ClaimedTask workerA = taskRepository
                    .claimDue("worker-a", 60).orElseThrow();
            jdbcTemplate.update("""
                    UPDATE scheduled_tasks SET lease_expires_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                    WHERE id=?
                    """, taskId);
            ScheduledTaskRepository.ClaimedTask workerB = taskRepository
                    .claimDue("worker-b", 60).orElseThrow();
            assertThat(workerA.id()).isEqualTo(taskId);
            assertThat(workerB.id()).isEqualTo(taskId);
            assertThat(workerA.leaseToken()).isNotEqualTo(workerB.leaseToken());
            assertThat(taskRepository.markSuccess(taskId, workerA.leaseToken())).isFalse();
            assertThat(taskRepository.markFailure(taskId, workerA.leaseToken(), "stale worker")).isFalse();
            assertThat(taskRepository.findById(taskId).orElseThrow().status()).isEqualTo("RUNNING");
            assertThat(taskRepository.markSuccess(taskId, workerB.leaseToken())).isTrue();
            assertThat(taskRepository.findById(taskId).orElseThrow().status()).isEqualTo("SUCCEEDED");
        } finally {
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE id=?", taskId);
        }
    }

    @Test
    void sameWorkerReclaimStillCannotUseOldLeaseToken() throws Exception {
        String key = "test-same-worker:" + UUID.randomUUID();
        long taskId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), key);
        try {
            ScheduledTaskRepository.ClaimedTask first = taskRepository
                    .claimDue("same-worker", 60).orElseThrow();
            jdbcTemplate.update("""
                    UPDATE scheduled_tasks SET lease_expires_at = UTC_TIMESTAMP(3) - INTERVAL 1 SECOND
                    WHERE id=?
                    """, taskId);
            ScheduledTaskRepository.ClaimedTask second = taskRepository
                    .claimDue("same-worker", 60).orElseThrow();

            assertThat(first.leaseToken()).isNotEqualTo(second.leaseToken());
            assertThat(taskRepository.markSuccess(taskId, first.leaseToken())).isFalse();
            assertThat(taskRepository.markFailure(taskId, first.leaseToken(), "stale same worker"))
                    .isFalse();
            assertThat(taskRepository.findById(taskId).orElseThrow().status()).isEqualTo("RUNNING");
            assertThat(taskRepository.markSuccess(taskId, second.leaseToken())).isTrue();
            assertThat(taskRepository.findById(taskId).orElseThrow().status()).isEqualTo("SUCCEEDED");
        } finally {
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE id=?", taskId);
        }
    }

    @Test
    void newLeaseTokenCanMarkSuccessAndFailure() throws Exception {
        String successKey = "test-token-success:" + UUID.randomUUID();
        long successId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), successKey);
        String failureKey = "test-token-failure:" + UUID.randomUUID();
        long failureId = taskRepository.insert(
                idGenerator.nextId(), "SEND_NOTIFICATION", "NOTIFICATION",
                idGenerator.nextId(), LocalDateTime.now(ZoneOffset.UTC), failureKey);
        try {
            ScheduledTaskRepository.ClaimedTask success = taskRepository
                    .claimDue("token-worker", 60).orElseThrow();
            assertThat(success.id()).isEqualTo(successId);
            assertThat(taskRepository.markSuccess(successId, success.leaseToken())).isTrue();
            assertThat(taskRepository.findById(successId).orElseThrow().status()).isEqualTo("SUCCEEDED");

            ScheduledTaskRepository.ClaimedTask failure = taskRepository
                    .claimDue("token-worker", 60).orElseThrow();
            assertThat(failure.id()).isEqualTo(failureId);
            assertThat(taskRepository.markFailure(
                    failureId, failure.leaseToken(), "expected failure")).isTrue();
            ScheduledTaskRepository.TaskRow row = taskRepository.findById(failureId).orElseThrow();
            assertThat(row.status()).isEqualTo("PENDING");
            assertThat(row.lastError()).isEqualTo("expected failure");
        } finally {
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE id IN (?, ?)", successId, failureId);
        }
    }

    @Test
    void lockWaitTimeout1205IsRetriedAndCommitsOnlyOneReservation() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Lock wait retry", true, true, true);
        image(product.id(), "source/lock-wait.png");

        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection blocker = DriverManager.getConnection(url, user, password)) {
            blocker.setAutoCommit(false);
            try (Statement statement = blocker.createStatement()) {
                statement.executeQuery(
                        "SELECT id FROM products WHERE id = " + product.id() + " FOR UPDATE");
            }
            Thread release = new Thread(() -> {
                try {
                    Thread.sleep(1500);
                    blocker.rollback();
                } catch (Exception ignored) {
                    // The test assertion reports the resulting failure.
                }
            });
            release.start();
            try {
                var detail = reservationService.create(actor(buyer.id()), product.id(), "retry me");
                assertThat(detail.summary().status()).isEqualTo("PENDING");
            } finally {
                release.join();
            }
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE product_id=?",
                Integer.class, product.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_snapshots WHERE product_id=?
                """, Integer.class, product.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.product_id=?
                """, Integer.class, product.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM notifications WHERE business_type='RESERVATION'
                  AND business_id IN (SELECT id FROM reservations WHERE product_id=?)
                """, Integer.class, product.id())).isEqualTo(1);
    }

    @Test
void retryAfterLockWaitCleansFilesCopiedByTheFailedAttempt() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Retry file cleanup", true, true, true);
        image(product.id(), "source/retry-cleanup.png");
        faultStorage.clearStoredKeys();
        CountDownLatch cleanupObserved = new CountDownLatch(1);
        CountDownLatch lockReleased = new CountDownLatch(1);
        faultStorage.observeCleanup(cleanupObserved, lockReleased);
        java.util.concurrent.atomic.AtomicReference<Throwable> releaseFailure = new java.util.concurrent.atomic.AtomicReference<>();

        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection blocker = DriverManager.getConnection(url, user, password)) {
            blocker.setAutoCommit(false);
            try (Statement statement = blocker.createStatement()) {
                // Lock the reservations table gap so the first attempt can copy
                // images but cannot insert its reservation row.
                statement.executeQuery("SELECT id FROM reservations FOR UPDATE");
            }
            Thread release = new Thread(() -> {
                try {
                    if (!cleanupObserved.await(10, TimeUnit.SECONDS)) throw new AssertionError("First failed transaction never cleaned its copied file");
                } catch (Throwable ex) {
                    releaseFailure.set(ex);
                } finally {
                    try {
                    blocker.rollback();
                    } catch (Exception ex) {
                        releaseFailure.compareAndSet(null, ex);
                    }
                    lockReleased.countDown();
                }
            });
            release.start();
            try {
                var detail = reservationService.create(actor(buyer.id()), product.id(), "retry files");
                assertThat(detail.summary().status()).isEqualTo("PENDING");
            } finally {
                release.join();
            }
        }

        assertThat(faultStorage.storedKeys()).hasSize(2);
        assertThat(releaseFailure.get()).isNull();
        String firstKey = faultStorage.storedKeys().get(0);
        String secondKey = faultStorage.storedKeys().get(1);
        assertThat(Files.exists(IMAGE_ROOT.resolve(firstKey))).isFalse();
        assertThat(Files.exists(IMAGE_ROOT.resolve(secondKey))).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE product_id=?",
                Integer.class, product.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                WHERE s.product_id=?
                """, Integer.class, product.id())).isEqualTo(1);
    }

    @Test
    void reverseOrderWithdrawAndProductLockCompletesWithoutCorruption() throws Exception {
        User seller = user("seller");
        User buyer = user("buyer");
        Product product = product(seller.id(), "Deadlock retry", true, true, true);
        image(product.id(), "source/deadlock.png");
        create(buyer.token(), product.id(), "please");
        long reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                Long.class, product.id());

        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection blocker = DriverManager.getConnection(url, user, password)) {
            blocker.setAutoCommit(false);
            try (Statement statement = blocker.createStatement()) {
                statement.executeQuery("SELECT id FROM reservations WHERE id = "
                        + reservationId + " FOR UPDATE");
            }

            java.util.concurrent.atomic.AtomicReference<Throwable> serviceFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Thread serviceCall = new Thread(() -> {
                try {
                    reservationService.withdraw(actor(buyer.id()), reservationId, "deadlock");
                } catch (Throwable ex) {
                    serviceFailure.set(ex);
                }
            });
            serviceCall.start();
            // Give the service transaction time to acquire products first and
            // then wait for the reservation. The blocker now takes the reverse
            // order, forcing a real MySQL deadlock.
            Thread.sleep(1000);
            Thread reverseLock = new Thread(() -> {
                try (Statement statement = blocker.createStatement()) {
                    statement.executeQuery("SELECT id FROM products WHERE id = "
                            + product.id() + " FOR UPDATE");
                } catch (Exception ignored) {
                    // Deadlock victim rollback is expected here as well.
                } finally {
                    try {
                        blocker.rollback();
                    } catch (Exception ignored) {
                        // best effort
                    }
                }
            });
            reverseLock.start();
            reverseLock.join();
            serviceCall.join();
            assertThat(serviceFailure.get()).isNull();
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE id=?", String.class, reservationId))
                .isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM notifications
                WHERE business_type='RESERVATION' AND business_id=?
                """, Integer.class, reservationId)).isEqualTo(2);
    }

    private void createNotificationAttemptFailureTrigger(long notificationId) throws Exception {
        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS test_fail_delivery_attempt");
            statement.execute("""
                    CREATE TRIGGER test_fail_delivery_attempt
                    BEFORE INSERT ON notification_delivery_attempts
                    FOR EACH ROW
                    BEGIN
                        DECLARE failure_message VARCHAR(128);
                        IF NEW.notification_id = %d THEN
                            SET failure_message = CONCAT(
                                'forced delivery attempt failure:', NEW.notification_id);
                            SIGNAL SQLSTATE '45000'
                                SET MESSAGE_TEXT = failure_message;
                        END IF;
                    END
                    """.formatted(notificationId));
        }
    }

    private void dropNotificationAttemptFailureTrigger() throws Exception {
        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS test_fail_delivery_attempt");
        }
    }

    private static long reservationIdFromSnapshotKey(String objectKey) {
        String[] parts = objectKey.split("/");
        if (parts.length < 2 || !"reservation-snapshots".equals(parts[0])) {
            throw new AssertionError("Unexpected reservation snapshot object key: " + objectKey);
        }
        return Long.parseLong(parts[1]);
    }

    private static long reservationIdFromTriggerFailure(Throwable failure) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "forced reservation task failure:(\\d+)");
        for (Throwable current = failure; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null) {
                java.util.regex.Matcher matcher = pattern.matcher(message);
                if (matcher.find()) {
                    return Long.parseLong(matcher.group(1));
                }
            }
        }
        throw new AssertionError("Trigger did not expose the reservation id", failure);
    }

    private void createReservationFailureTrigger() throws Exception {
        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS test_force_reservation_failure");
            statement.execute("""
                    CREATE TRIGGER test_force_reservation_failure
                    BEFORE INSERT ON scheduled_tasks
                    FOR EACH ROW
                    BEGIN
                        DECLARE failure_message VARCHAR(128);
                        IF NEW.task_type = 'RESERVATION_RESPONSE_TIMEOUT' THEN
                            SET failure_message = CONCAT(
                                'forced reservation task failure:', NEW.business_id);
                            SIGNAL SQLSTATE '45000'
                                SET MESSAGE_TEXT = failure_message;
                        END IF;
                    END
                    """);
        }
    }

    private void dropReservationFailureTrigger() throws Exception {
        String url = requireEnv("TEST_FLYWAY_DB_URL");
        String user = requireEnv("TEST_FLYWAY_DB_USERNAME");
        String password = requireEnv("TEST_FLYWAY_DB_PASSWORD");
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS test_force_reservation_failure");
        }
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing test database environment variable: " + name);
        }
        return value;
    }

    private boolean attemptCreate(CountDownLatch start, User buyer, Product product) {
        try {
            start.await();
            reservationService.create(actor(buyer.id()), product.id(), "race");
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private void makeReservationTasksDue(long reservationId) {
        jdbcTemplate.update("""
                UPDATE scheduled_tasks
                SET scheduled_at = UTC_TIMESTAMP(3)
                WHERE (business_type = 'RESERVATION' AND business_id = ?)
                   OR (business_type = 'NOTIFICATION' AND business_id IN
                       (SELECT id FROM notifications WHERE business_id = ?))
                """, reservationId, reservationId);
    }

    private void runAllDueTasks() {
        for (int i = 0; i < 50; i++) {
            if (!taskExecutor.runOne()) {
                return;
            }
        }
        throw new AssertionError("Too many scheduled tasks");
    }

    private long countSnapshotFiles() throws IOException {
        Path root = IMAGE_ROOT.resolve("reservation-snapshots");
        if (!Files.exists(root)) {
            return 0;
        }
        try (var stream = Files.walk(root)) {
            return stream.filter(Files::isRegularFile).count();
        }
    }

    private com.neighbortrade.security.authentication.AuthenticatedUser actor(long userId) {
        return new com.neighbortrade.security.authentication.AuthenticatedUser(
                userId, "fixture", "Fixture", Set.of("USER"));
    }

    private JsonNode notifications(String token, String query) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/my/notifications" + query)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return json(result).path("data");
    }

    private MvcResult create(String token, long productId, String message) throws Exception {
        return mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", productId, "requestMessage", message))))
                .andReturn();
    }

    

    private User admin() {
        long id = idGenerator.nextId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbcTemplate.update("""
                INSERT INTO users (id, username, email, password_hash, display_name, status)
                VALUES (?, ?, ?, 'fixture-hash', ?, 'ACTIVE')
                """, id, "admin_" + suffix, "admin_" + suffix + "@example.com",
                "Fixture admin");
        jdbcTemplate.update("INSERT INTO user_roles (user_id, role_id) VALUES (?, 3)", id);
        userIds.add(id);
        return new User(id, jwtService.createAccessToken(id, Set.of("ADMIN")));
    }

    private User user(String prefix) {
        long id = idGenerator.nextId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbcTemplate.update("""
                INSERT INTO users (id, username, email, password_hash, display_name, status)
                VALUES (?, ?, ?, 'fixture-hash', ?, 'ACTIVE')
                """, id, prefix + "_" + suffix, prefix + "_" + suffix + "@example.com",
                "Fixture " + prefix);
        jdbcTemplate.update("INSERT INTO user_roles (user_id, role_id) VALUES (?, 1)", id);
        userIds.add(id);
        return new User(id, jwtService.createAccessToken(id, Set.of("USER")));
    }

    private Product product(long sellerId, String title, boolean approved, boolean listed, boolean withImage) {
        long categoryId = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
                VALUES (?, NULL, ?, ?, NULL, 10, 1)
                """, categoryId, "RES_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10),
                "Reservation Category");
        categoryIds.add(categoryId);
        long productId = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO products
                    (id, seller_id, category_id, title, description, price, condition_code,
                     defects, usage_description, repair_history, province_code, city_code,
                     district_code, location_text, audit_status, listing_status, published_at)
                VALUES (?, ?, ?, ?, ?, 128.50, 'GOOD', 'snapshot defect', 'snapshot usage',
                        'snapshot repair', '310000', '310100', '310101', 'Shanghai',
                        ?, ?, UTC_TIMESTAMP(3))
                """, productId, sellerId, categoryId, title,
                "Snapshot description for " + title,
                approved ? "APPROVED" : "PENDING",
                listed ? "LISTED" : "DRAFT");
        productIds.add(productId);
        return new Product(productId, withImage);
    }

    private long image(long productId, String objectKey) throws IOException {
        byte[] bytes = pngBytes();
        Path target = IMAGE_ROOT.resolve(objectKey);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
        long id = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO product_images
                    (id, product_id, storage_provider, bucket_name, object_key,
                     original_filename, mime_type, file_size_bytes, width_px, height_px,
                     sort_order, is_cover)
                VALUES (?, ?, 'LOCAL', NULL, ?, 'fixture.png', 'image/png', ?, 10, 10, 0, 1)
                """, id, productId, objectKey, bytes.length);
        return id;
    }

    private static byte[] pngBytes() throws IOException {
        BufferedImage image = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static Path createImageRoot() {
        try {
            return Files.createTempDirectory("neighbortrade-reservation-images");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private record User(long id, String token) {
    }

    private record Product(long id, boolean withImage) {
    }

    @TestConfiguration
    static class StorageConfig {

        @Bean
        @Primary
        FaultInjectingImageStorage faultInjectingImageStorage(LocalProductImageStorage delegate) {
            return new FaultInjectingImageStorage(delegate);
        }
    }

    static final class FaultInjectingImageStorage implements ProductImageStorage {

        enum Mode {
            NORMAL,
            FAIL_BEFORE_STORE,
            FAIL_AFTER_STORE
        }

        private final ProductImageStorage delegate;
        private final List<String> storedKeys = new CopyOnWriteArrayList<>();
        private volatile Mode mode = Mode.NORMAL;
        private volatile CountDownLatch cleanupObserved;
        private volatile CountDownLatch resumeAfterCleanup;

        FaultInjectingImageStorage(ProductImageStorage delegate) {
            this.delegate = delegate;
        }

        void reset() {
            mode = Mode.NORMAL;
            storedKeys.clear();
            cleanupObserved = null;
            resumeAfterCleanup = null;
        }

        void observeCleanup(CountDownLatch observed, CountDownLatch released) {
            cleanupObserved=observed; resumeAfterCleanup=released;
        }

        void failBeforeStore() {
            mode = Mode.FAIL_BEFORE_STORE;
        }

        void failAfterStore() {
            mode = Mode.FAIL_AFTER_STORE;
        }

        void clearStoredKeys() {
            storedKeys.clear();
        }

        List<String> storedKeys() {
            return List.copyOf(storedKeys);
        }

        @Override
        public Optional<StoredImageContent> load(String storageProvider,
                                                  String bucketName,
                                                  String objectKey) {
            return delegate.load(storageProvider, bucketName, objectKey);
        }

        @Override
        public void store(String objectKey, byte[] bytes) throws IOException {
            if (mode == Mode.FAIL_BEFORE_STORE) {
                throw new IOException("simulated store failure before publish");
            }
            delegate.store(objectKey, bytes);
            storedKeys.add(objectKey);
            if (mode == Mode.FAIL_AFTER_STORE) {
                // The real store has atomically published the target. This
                // simulates a subsequent finally-block cleanup failure.
                throw new IOException("simulated temporary-file cleanup failure after publish");
            }
        }

        @Override
        public void delete(String objectKey) throws IOException {
            delegate.delete(objectKey);
            var observed=cleanupObserved; var released=resumeAfterCleanup;
            if(observed!=null) {
                cleanupObserved=null; resumeAfterCleanup=null;
                observed.countDown();
                try {
                    if(!released.await(10,TimeUnit.SECONDS))throw new IOException("Test blocker did not release its real database lock");
                } catch(InterruptedException ex) { Thread.currentThread().interrupt();throw new IOException(ex); }
            }
        }
    }
}

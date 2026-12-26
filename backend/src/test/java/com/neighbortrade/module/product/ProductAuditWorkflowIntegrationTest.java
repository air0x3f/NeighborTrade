package com.neighbortrade.module.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.RoleRepository;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.security.jwt.JwtService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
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
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductAuditWorkflowIntegrationTest {

    private static final Path IMAGE_ROOT;
    private static final byte[] PNG;

    static {
        try {
            IMAGE_ROOT = Files.createTempDirectory("neighbortrade-stage3-images");
            PNG = png();
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void imageRoot(DynamicPropertyRegistry registry) {
        registry.add("neighbortrade.storage.image-root", IMAGE_ROOT::toString);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private ProductTestFixture fixture;
    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> categoryIds = new ArrayList<>();
    private final List<Long> userIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
    }

    @AfterEach
    void cleanDatabase() throws IOException {
        for (Long productId : productIds) {
            jdbcTemplate.update("DELETE FROM audit_logs WHERE business_type='PRODUCT' AND business_id=?", productId);
            jdbcTemplate.update("DELETE FROM product_audits WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM reservations WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE task_type='FAN_OUT' AND business_id=?",productId);
            jdbcTemplate.update("DELETE FROM community_publications WHERE product_id=?",productId);
            jdbcTemplate.update("DELETE FROM product_price_events WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM listing_prices WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id=?", productId);
        }
        for (Long categoryId : categoryIds) {
            jdbcTemplate.update("DELETE FROM categories WHERE id=?", categoryId);
        }
        for (Long userId : userIds) {
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id=?", userId);
            jdbcTemplate.update("DELETE FROM account_sessions WHERE user_id=?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id=?", userId);
        }
        productIds.clear();
        categoryIds.clear();
        userIds.clear();
        deleteFiles();
    }

    @AfterAll
    static void cleanRoot() throws IOException {
        if (Files.exists(IMAGE_ROOT)) {
            try (var paths = Files.walk(IMAGE_ROOT)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // best effort
                    }
                });
            }
        }
    }

    @Test
    void submissionRequiresAuthenticationOwnershipAndImages() throws Exception {
        UserContext owner = user("USER");
        ProductContext product = product(owner, false);

        mockMvc.perform(post("/api/my/products/{id}/submit-audit", product.id()))
                .andExpect(status().isUnauthorized());

        UserContext other = user("USER");
        mockMvc.perform(post("/api/my/products/{id}/submit-audit", product.id())
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden());

        submit(product.id(), owner.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("product must have at least one valid image before audit submission"));
    }

    @Test
    void incompleteProductCannotBeSubmittedForAudit() throws Exception {
        UserContext owner = user("USER");
        ProductContext product = product(owner, true);
        jdbcTemplate.update("UPDATE products SET title='   ' WHERE id=?", product.id());

        submit(product.id(), owner.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("title is invalid"));
        assertThat(auditCount(product.id(), "PRODUCT_SUBMITTED_FOR_AUDIT")).isZero();
    }

    @Test
    void validSubmissionTracksSubmittedStateAndDoesNotCreateAuditDecision() throws Exception {
        UserContext owner = user("USER");
        ProductContext product = product(owner, true);

        submit(product.id(), owner.token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitted").value(true))
                .andExpect(jsonPath("$.data.auditStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.history").isEmpty());

        assertThat(auditCount(product.id(), "PRODUCT_SUBMITTED_FOR_AUDIT")).isEqualTo(1);
        assertThat(decisionCount(product.id())).isZero();
        assertThat(productState(product.id(), "audit_status")).isEqualTo("PENDING");
        assertThat(productState(product.id(), "listing_status")).isEqualTo("DRAFT");
    }

    @Test
    void duplicateSubmissionIsRejectedWithoutDuplicateSubmissionRecord() throws Exception {
        UserContext owner = user("USER");
        ProductContext product = product(owner, true);

        submit(product.id(), owner.token()).andExpect(status().isOk());
        submit(product.id(), owner.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_ALREADY_SUBMITTED"));

        assertThat(auditCount(product.id(), "PRODUCT_SUBMITTED_FOR_AUDIT")).isEqualTo(1);
        assertThat(decisionCount(product.id())).isZero();
    }

    @Test
    void submittedProductCannotBeEditedOrHaveImagesChanged() throws Exception {
        UserContext owner = user("USER");
        ProductContext product = product(owner, true);
        submit(product.id(), owner.token()).andExpect(status().isOk());

        mockMvc.perform(put("/api/products/{id}", product.id())
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType("application/json")
                        .content(updateBody(product.id(), "changed")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_AUDIT_LOCKED"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/my/products/{id}/images", product.id())
                        .file(new MockMultipartFile("file", "blocked.png", "image/png", PNG))
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_AUDIT_LOCKED"));
    }

    @Test
    void pendingListContainsOnlySubmittedProductsAndIsAuditorOnly() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        UserContext normal = user("USER");
        ProductContext draft = product(seller, true);
        ProductContext submitted = product(seller, true);
        submit(submitted.id(), seller.token()).andExpect(status().isOk());

        mockMvc.perform(get("/api/auditor/products/pending")
                        .header("Authorization", "Bearer " + normal.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/auditor/products/pending"))
                .andExpect(status().isUnauthorized());

        MvcResult result = mockMvc.perform(get("/api/auditor/products/pending?page=0&size=20&sort=oldest")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode content = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("content");
        List<Long> ids = new ArrayList<>();
        content.forEach(node -> ids.add(node.path("id").asLong()));
        assertThat(ids).contains(submitted.id());
        assertThat(ids).doesNotContain(draft.id());
    }

    @Test
    void auditorCanReadDetailImagesAndHistoryButPublicCannot() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        long imageId = coverImageId(product.id());
        submit(product.id(), seller.token()).andExpect(status().isOk());

        mockMvc.perform(get("/api/auditor/products/{id}", product.id())
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitted").value(true))
                .andExpect(jsonPath("$.data.images[0].previewUrl")
                        .value("/api/auditor/products/" + product.id() + "/images/" + imageId + "/content"));

        mockMvc.perform(get("/api/auditor/products/{id}/images/{imageId}/content", product.id(), imageId)
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType("image/png"));

        mockMvc.perform(get("/api/products/{id}", product.id()))
                .andExpect(status().isNotFound());
    }

    @Test
    void approvalDoesNotListProductAndWritesOneDecision() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());

        mockMvc.perform(post("/api/auditor/products/{id}/approve", product.id())
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType("application/json")
                        .content("{\"note\":\"looks good\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.auditStatus").value("APPROVED"))
                .andExpect(jsonPath("$.data.listingStatus").value("DRAFT"))
                .andExpect(jsonPath("$.data.history[0].decision").value("APPROVED"));

        assertThat(decisionCount(product.id())).isEqualTo(1);
        assertThat(productState(product.id(), "audit_status")).isEqualTo("APPROVED");
        assertThat(productState(product.id(), "listing_status")).isEqualTo("DRAFT");
        mockMvc.perform(get("/api/products/{id}", product.id()))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectionRequiresReasonAndSellerCanSeeIt() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());

        mockMvc.perform(post("/api/auditor/products/{id}/reject", product.id())
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType("application/json")
                        .content("{\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());
        assertThat(productState(product.id(), "audit_status")).isEqualTo("PENDING");

        mockMvc.perform(post("/api/auditor/products/{id}/reject", product.id())
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType("application/json")
                        .content("{\"reason\":\"images do not match the description\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.auditStatus").value("REJECTED"))
                .andExpect(jsonPath("$.data.history[0].note").value("images do not match the description"));

        mockMvc.perform(get("/api/my/products/{id}/audit-history", product.id())
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.auditStatus").value("REJECTED"))
                .andExpect(jsonPath("$.data.history[0].decision").value("REJECTED"))
                .andExpect(jsonPath("$.data.history[0].note").value("images do not match the description"));
    }

    @Test
    void rejectedProductCanBeEditedAndResubmittedWithoutOverwritingHistory() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        reject(product.id(), auditor.token(), "first rejection").andExpect(status().isOk());

        mockMvc.perform(put("/api/products/{id}", product.id())
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType("application/json")
                        .content(updateBody(product.id(), "fixed title")))
                .andExpect(status().isOk());
        submit(product.id(), seller.token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.auditStatus").value("PENDING"));
        reject(product.id(), auditor.token(), "second rejection").andExpect(status().isOk());

        MvcResult result = mockMvc.perform(get("/api/my/products/{id}/audit-history", product.id())
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode history = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("history");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).path("note").asText()).isEqualTo("second rejection");
        assertThat(history.get(1).path("note").asText()).isEqualTo("first rejection");
    }

    @Test
    void approvalAndRejectionRequireAnOpenSubmissionAndPendingStatus() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext draft = product(seller, true);

        approve(draft.id(), auditor.token()).andExpect(status().isConflict());
        assertThat(decisionCount(draft.id())).isZero();

        submit(draft.id(), seller.token()).andExpect(status().isOk());
        approve(draft.id(), auditor.token()).andExpect(status().isOk());
        approve(draft.id(), auditor.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_STATE_CONFLICT"));
        assertThat(decisionCount(draft.id())).isEqualTo(1);
    }

    @Test
    void listingRequiresApprovalAndValidCoverAndDoesNotChangeAuditHistory() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);

        list(product.id(), seller.token()).andExpect(status().isConflict());

        submit(product.id(), seller.token()).andExpect(status().isOk());
        approve(product.id(), auditor.token()).andExpect(status().isOk());
        list(product.id(), seller.token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.listingStatus").value("LISTED"));
        list(product.id(), seller.token()).andExpect(status().isConflict());

        assertThat(productState(product.id(), "audit_status")).isEqualTo("APPROVED");
        assertThat(productState(product.id(), "listing_status")).isEqualTo("LISTED");
        assertThat(decisionCount(product.id())).isEqualTo(1);
        mockMvc.perform(get("/api/products/{id}", product.id()))
                .andExpect(status().isOk());
    }

    @Test
    void listingWithoutCoverAndListingSoldProductAreRejected() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext noCover = product(seller, false);
        String noCoverKey = "stage3/no-cover-" + UUID.randomUUID() + ".png";
        fixture.createImage(noCover.id(), noCoverKey, "image/png", false, 0);
        writeImage(noCoverKey);
        submit(noCover.id(), seller.token()).andExpect(status().isOk());
        approve(noCover.id(), auditor.token()).andExpect(status().isOk());
        list(noCover.id(), seller.token()).andExpect(status().isConflict());

        ProductContext sold = product(seller, true);
        submit(sold.id(), seller.token()).andExpect(status().isOk());
        approve(sold.id(), auditor.token()).andExpect(status().isOk());
        jdbcTemplate.update("UPDATE products SET listing_status='SOLD' WHERE id=?", sold.id());
        list(sold.id(), seller.token()).andExpect(status().isConflict());
    }

    @Test
    void delistIsOwnerOnlyAndRepeatedDelistIsStable() throws Exception {
        UserContext seller = user("USER");
        UserContext other = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        approve(product.id(), auditor.token()).andExpect(status().isOk());
        list(product.id(), seller.token()).andExpect(status().isOk());

        delist(product.id(), other.token()).andExpect(status().isForbidden());
        delist(product.id(), seller.token()).andExpect(status().isOk());
        assertThat(productState(product.id(), "listing_status")).isEqualTo("DELISTED");
        delist(product.id(), seller.token()).andExpect(status().isConflict());
        mockMvc.perform(get("/api/products/{id}", product.id()))
                .andExpect(status().isNotFound());
    }

    @Test
    void activeReservationBlocksSubmissionListingDelistingAndForceDelistWithoutChangingReservation() throws Exception {
        UserContext seller = user("USER");
        UserContext buyer = user("USER");
        UserContext auditor = user("AUDITOR");
        UserContext admin = user("ADMIN");

        ProductContext draft = product(seller, true);
        fixture.createReservation(draft.id(), buyer.id(), seller.id(),
                com.neighbortrade.common.contract.ReservationStatus.PENDING);
        submit(draft.id(), seller.token()).andExpect(status().isConflict());
        assertThat(reservationStatus(draft.id())).isEqualTo("PENDING");

        ProductContext listed = product(seller, true);
        submit(listed.id(), seller.token()).andExpect(status().isOk());
        approve(listed.id(), auditor.token()).andExpect(status().isOk());
        list(listed.id(), seller.token()).andExpect(status().isOk());
        fixture.createReservation(listed.id(), buyer.id(), seller.id(),
                com.neighbortrade.common.contract.ReservationStatus.PENDING);
        delist(listed.id(), seller.token()).andExpect(status().isConflict());
        forceDelist(listed.id(), admin.token(), "policy").andExpect(status().isConflict());
        assertThat(productState(listed.id(), "listing_status")).isEqualTo("LISTED");
        assertThat(reservationStatus(listed.id())).isEqualTo("PENDING");
    }

    @Test
    void adminForceDelistRequiresAdminReasonAndRecordsAuditWithoutPenalty() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        UserContext admin = user("ADMIN");
        UserContext ordinary = user("USER");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        approve(product.id(), auditor.token()).andExpect(status().isOk());
        list(product.id(), seller.token()).andExpect(status().isOk());

        forceDelist(product.id(), ordinary.token(), "not admin").andExpect(status().isForbidden());
        forceDelist(product.id(), admin.token(), "   ").andExpect(status().isBadRequest());
        forceDelist(product.id(), admin.token(), "forced by policy")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.listingStatus").value("DELISTED"));

        assertThat(productState(product.id(), "listing_status")).isEqualTo("DELISTED");
        assertThat(productState(product.id(), "audit_status")).isEqualTo("APPROVED");
        assertThat(auditCount(product.id(), "PRODUCT_FORCE_DELISTED")).isEqualTo(1);
        assertThat(auditActorType(product.id(), "PRODUCT_FORCE_DELISTED")).isEqualTo("ADMIN");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM punishments WHERE user_id=?", Integer.class, seller.id()))
                .isZero();
    }

    @Test
    void concurrentAuditDecisionsProduceOnlyOneHistoryRow() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/auditor/products/{id}/approve", product.id())
                                    .header("Authorization", "Bearer " + auditor.token())
                                    .contentType("application/json")
                                    .content("{}"))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = List.of(
                    results.get(0).get(15, TimeUnit.SECONDS),
                    results.get(1).get(15, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(decisionCount(product.id())).isEqualTo(1);
        assertThat(productState(product.id(), "audit_status")).isEqualTo("APPROVED");
    }

    @Test
    void auditorCannotApproveOrRejectOwnProduct() throws Exception {
        UserContext ownerAuditor = user("USER", "AUDITOR");
        ProductContext product = product(ownerAuditor, true);
        submit(product.id(), ownerAuditor.token()).andExpect(status().isOk());

        approve(product.id(), ownerAuditor.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SELF_REVIEW_NOT_ALLOWED"));
        reject(product.id(), ownerAuditor.token(), "self reject")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SELF_REVIEW_NOT_ALLOWED"));

        assertThat(decisionCount(product.id())).isZero();
        assertThat(auditCount(product.id(), "PRODUCT_AUDIT_APPROVED")).isZero();
        assertThat(auditCount(product.id(), "PRODUCT_AUDIT_REJECTED")).isZero();
        assertThat(productState(product.id(), "audit_status")).isEqualTo("PENDING");
    }

    @Test
    void administratorCannotApproveOrRejectOwnProduct() throws Exception {
        UserContext ownerAdmin = user("USER", "ADMIN");
        ProductContext product = product(ownerAdmin, true);
        submit(product.id(), ownerAdmin.token()).andExpect(status().isOk());

        approve(product.id(), ownerAdmin.token())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SELF_REVIEW_NOT_ALLOWED"));
        reject(product.id(), ownerAdmin.token(), "self reject")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SELF_REVIEW_NOT_ALLOWED"));

        assertThat(decisionCount(product.id())).isZero();
        assertThat(auditCount(product.id(), "PRODUCT_AUDIT_APPROVED")).isZero();
        assertThat(auditCount(product.id(), "PRODUCT_AUDIT_REJECTED")).isZero();
        assertThat(productState(product.id(), "audit_status")).isEqualTo("PENDING");
    }

    @Test
    void auditorAndAdministratorCanApproveOtherUsersProduct() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        UserContext admin = user("ADMIN");
        ProductContext first = product(seller, true);
        submit(first.id(), seller.token()).andExpect(status().isOk());
        approve(first.id(), auditor.token()).andExpect(status().isOk());

        ProductContext second = product(seller, true);
        submit(second.id(), seller.token()).andExpect(status().isOk());
        approve(second.id(), admin.token()).andExpect(status().isOk());
    }

    @Test
    void decisionTimestampEarlierThanSubmissionStillClosesTheLifecycle() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        approve(product.id(), auditor.token()).andExpect(status().isOk());

        // Simulate a database clock rollback: the decision timestamp is earlier
        // than the submission. Only the Snowflake id may decide the latest event.
        jdbcTemplate.update("""
                UPDATE audit_logs SET created_at='2026-01-02 00:00:00.000'
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_SUBMITTED_FOR_AUDIT'
                """, product.id());
        jdbcTemplate.update("""
                UPDATE audit_logs SET created_at='2026-01-01 00:00:00.000'
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_AUDIT_APPROVED'
                """, product.id());
        jdbcTemplate.update(
                "UPDATE product_audits SET decided_at='2026-01-01 00:00:00.000' WHERE product_id=?",
                product.id());

        assertThat(historySubmitted(product.id(), seller.token())).isFalse();
        JsonNode pending = pendingPage(auditor.token());
        assertThat(pending.path("totalElements").asLong()).isZero();
        assertThat(pending.path("content").toString()).doesNotContain(String.valueOf(product.id()));
    }

    @Test
    void clockRollbackOnResubmissionStillOpensANewRound() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        reject(product.id(), auditor.token(), "first").andExpect(status().isOk());
        submit(product.id(), seller.token()).andExpect(status().isOk());

        // The new submission has a newer Snowflake id but an artificially older
        // database timestamp than the rejection it follows.
        jdbcTemplate.update("""
                UPDATE audit_logs SET created_at='2026-01-01 00:00:00.000'
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_SUBMITTED_FOR_AUDIT'
                """, product.id());
        jdbcTemplate.update("""
                UPDATE audit_logs SET created_at='2026-01-05 00:00:00.000'
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_AUDIT_REJECTED'
                """, product.id());
        jdbcTemplate.update(
                "UPDATE product_audits SET decided_at='2026-01-05 00:00:00.000' WHERE product_id=?",
                product.id());

        assertThat(historySubmitted(product.id(), seller.token())).isTrue();
        JsonNode pending = pendingPage(auditor.token());
        assertThat(pending.path("totalElements").asLong()).isEqualTo(1);
        assertThat(pending.path("content").toString()).contains(String.valueOf(product.id()));
    }

    @Test
    void latestSubmissionTimeComesFromTheLatestSubmissionEventId() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        reject(product.id(), auditor.token(), "first").andExpect(status().isOk());
        submit(product.id(), seller.token()).andExpect(status().isOk());

        List<Long> submissionIds = jdbcTemplate.queryForList("""
                SELECT id FROM audit_logs
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_SUBMITTED_FOR_AUDIT'
                ORDER BY id
                """, Long.class, product.id());
        assertThat(submissionIds).hasSize(2);
        jdbcTemplate.update("UPDATE audit_logs SET created_at='2026-03-01 00:00:00.000' WHERE id=?",
                submissionIds.get(0));
        jdbcTemplate.update("UPDATE audit_logs SET created_at='2026-01-01 00:00:00.000' WHERE id=?",
                submissionIds.get(1));

        assertThat(historySubmittedAt(product.id(), seller.token()))
                .isEqualTo(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(historySubmitted(product.id(), seller.token())).isTrue();
    }

    @Test
    void pendingQueueOldestAndNewestUseSubmissionEventIdsNotTimestamps() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext first = product(seller, true);
        ProductContext second = product(seller, true);
        submit(first.id(), seller.token()).andExpect(status().isOk());
        submit(second.id(), seller.token()).andExpect(status().isOk());

        // Reverse the displayed timestamps: first has a later created_at, but a
        // smaller submission event id.
        long firstSubmissionId = jdbcTemplate.queryForObject("""
                SELECT MAX(id) FROM audit_logs
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_SUBMITTED_FOR_AUDIT'
                """, Long.class, first.id());
        long secondSubmissionId = jdbcTemplate.queryForObject("""
                SELECT MAX(id) FROM audit_logs
                WHERE business_type='PRODUCT' AND business_id=?
                  AND action_type='PRODUCT_SUBMITTED_FOR_AUDIT'
                """, Long.class, second.id());
        jdbcTemplate.update("UPDATE audit_logs SET created_at='2026-02-01 00:00:00.000' WHERE id=?",
                firstSubmissionId);
        jdbcTemplate.update("UPDATE audit_logs SET created_at='2026-01-01 00:00:00.000' WHERE id=?",
                secondSubmissionId);

        JsonNode oldest = pendingPage(auditor.token(), "oldest");
        assertThat(oldest.path("totalElements").asLong()).isEqualTo(2);
        assertThat(pendingIds(oldest)).containsExactly(first.id(), second.id());

        JsonNode newest = pendingPage(auditor.token(), "newest");
        assertThat(newest.path("totalElements").asLong()).isEqualTo(2);
        assertThat(pendingIds(newest)).containsExactly(second.id(), first.id());
    }

    @Test
    void equalTimestampDecisionIsStillRecognizedAsClosed() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        approve(product.id(), auditor.token()).andExpect(status().isOk());

        forceLifecycleTimestamp(product.id(), LocalDateTime.of(2026, 1, 1, 0, 0, 0, 123_000_000));
        assertThat(historySubmitted(product.id(), seller.token())).isFalse();
        assertThat(pendingProductIds(auditor.token())).doesNotContain(product.id());
    }

    @Test
    void equalTimestampResubmissionIsRecognizedAsANewOpenRound() throws Exception {
        UserContext seller = user("USER");
        UserContext auditor = user("AUDITOR");
        ProductContext product = product(seller, true);
        submit(product.id(), seller.token()).andExpect(status().isOk());
        reject(product.id(), auditor.token(), "first").andExpect(status().isOk());
        forceLifecycleTimestamp(product.id(), LocalDateTime.of(2026, 1, 1, 0, 0, 0, 123_000_000));
        assertThat(historySubmitted(product.id(), seller.token())).isFalse();

        submit(product.id(), seller.token()).andExpect(status().isOk());
        forceLifecycleTimestamp(product.id(), LocalDateTime.of(2026, 1, 1, 0, 0, 0, 123_000_000));
        assertThat(historySubmitted(product.id(), seller.token())).isTrue();
        assertThat(pendingProductIds(auditor.token())).contains(product.id());
    }

    @Test
    void missingProductAndNonOwnerWorkflowOperationsReturnStableErrors() throws Exception {
        UserContext owner = user("USER");
        UserContext other = user("USER");
        ProductContext product = product(owner, true);
        submit(999999999L, owner.token()).andExpect(status().isNotFound());
        submit(product.id(), other.token()).andExpect(status().isForbidden());
        list(product.id(), other.token()).andExpect(status().isForbidden());
        delist(product.id(), other.token()).andExpect(status().isForbidden());
    }

    private boolean historySubmitted(long productId, String token) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/my/products/{id}/audit-history", productId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("submitted").asBoolean();
    }

    private JsonNode pendingPage(String auditorToken) throws Exception {
        return pendingPage(auditorToken, "oldest");
    }

    private JsonNode pendingPage(String auditorToken, String sort) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auditor/products/pending?page=0&size=100&sort=" + sort)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<Long> pendingProductIds(String auditorToken) throws Exception {
        return pendingIds(pendingPage(auditorToken));
    }

    private List<Long> pendingIds(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.path("content").forEach(node -> ids.add(node.path("id").asLong()));
        return ids;
    }

    private java.time.Instant historySubmittedAt(long productId, String token) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/my/products/{id}/audit-history", productId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        String value = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("submittedAt").asText();
        return java.time.Instant.parse(value);
    }

    private void forceLifecycleTimestamp(long productId, LocalDateTime timestamp) {
        Timestamp value = Timestamp.valueOf(timestamp);
        jdbcTemplate.update("""
                UPDATE audit_logs
                SET created_at = ?
                WHERE business_type = 'PRODUCT'
                  AND business_id = ?
                  AND action_type IN (
                      'PRODUCT_SUBMITTED_FOR_AUDIT',
                      'PRODUCT_AUDIT_APPROVED',
                      'PRODUCT_AUDIT_REJECTED'
                  )
                """, value, productId);
        jdbcTemplate.update("UPDATE product_audits SET decided_at = ? WHERE product_id = ?",
                value, productId);
    }

    private org.springframework.test.web.servlet.ResultActions submit(long productId, String token) throws Exception {
        return mockMvc.perform(post("/api/my/products/{id}/submit-audit", productId)
                .header("Authorization", "Bearer " + token));
    }

    private org.springframework.test.web.servlet.ResultActions approve(long productId, String token) throws Exception {
        return mockMvc.perform(post("/api/auditor/products/{id}/approve", productId)
                .header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .content("{}"));
    }

    private org.springframework.test.web.servlet.ResultActions reject(long productId, String token, String reason) throws Exception {
        return mockMvc.perform(post("/api/auditor/products/{id}/reject", productId)
                .header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .content(objectMapper.writeValueAsString(java.util.Map.of("reason", reason))));
    }

    private org.springframework.test.web.servlet.ResultActions list(long productId, String token) throws Exception {
        return mockMvc.perform(post("/api/my/products/{id}/list", productId)
                .header("Authorization", "Bearer " + token));
    }

    private org.springframework.test.web.servlet.ResultActions delist(long productId, String token) throws Exception {
        return mockMvc.perform(post("/api/my/products/{id}/delist", productId)
                .header("Authorization", "Bearer " + token));
    }

    private org.springframework.test.web.servlet.ResultActions forceDelist(long productId, String token, String reason) throws Exception {
        return mockMvc.perform(post("/api/admin/products/{id}/force-delist", productId)
                .header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .content(objectMapper.writeValueAsString(java.util.Map.of("reason", reason))));
    }

    private UserContext user(String... roles) {
        UserEntity user = new UserEntity();
        user.setId(idGenerator.nextId());
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        user.setUsername("audit_" + suffix);
        user.setEmail("audit_" + suffix + "@example.com");
        user.setPasswordHash(passwordEncoder.encode("Password123!"));
        user.setDisplayName("Audit Test User");
        user.setStatus(UserStatus.ACTIVE);
        for (String role : roles) {
            user.addRole(roleRepository.findByRoleCode(role).orElseThrow());
        }
        userRepository.saveAndFlush(user);
        userIds.add(user.getId());
        return new UserContext(user.getId(), jwtService.createAccessToken(user.getId(), Set.of(roles)));
    }

    private ProductContext product(UserContext owner, boolean withCover) {
        long categoryId = fixture.createCategory(null, unique("AUDIT_CAT"), 1, true);
        long productId = fixture.createProduct(owner.id(), categoryId, unique("audit-product"),
                AuditStatus.PENDING, ListingStatus.DRAFT);
        categoryIds.add(categoryId);
        productIds.add(productId);
        if (withCover) {
            addImage(productId, true);
        }
        return new ProductContext(productId);
    }

    private void addImage(long productId, boolean cover) {
        String key = "stage3/" + productId + "-" + UUID.randomUUID() + ".png";
        fixture.createImage(productId, key, "image/png", cover, 0);
        writeImage(key);
    }

    private static void writeImage(String key) {
        try {
            Path target = IMAGE_ROOT.resolve(key);
            Files.createDirectories(target.getParent());
            Files.write(target, PNG);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private long coverImageId(long productId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM product_images WHERE product_id=? AND is_cover=1", Long.class, productId);
    }

    private String updateBody(long productId, String title) throws Exception {
        LocalDateTime updatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM products WHERE id=?", LocalDateTime.class, productId);
        return objectMapper.writeValueAsString(java.util.Map.ofEntries(
                java.util.Map.entry("categoryId", jdbcTemplate.queryForObject(
                        "SELECT category_id FROM products WHERE id=?", Long.class, productId)),
                java.util.Map.entry("title", title),
                java.util.Map.entry("description", "Updated description"),
                java.util.Map.entry("price", 12.00),
                java.util.Map.entry("conditionCode", "GOOD"),
                java.util.Map.entry("defects", "none"),
                java.util.Map.entry("usageDescription", "light use"),
                java.util.Map.entry("provinceCode", "310000"),
                java.util.Map.entry("cityCode", "310100"),
                java.util.Map.entry("districtCode", "310101"),
                java.util.Map.entry("locationText", "Shanghai"),
                java.util.Map.entry("expectedUpdatedAt", updatedAt.toInstant(ZoneOffset.UTC).toString())));
    }

    private String productState(long productId, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM products WHERE id=?", String.class, productId);
    }

    private int decisionCount(long productId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_audits WHERE product_id=?", Integer.class, productId);
    }

    private int auditCount(long productId, String action) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM audit_logs
                WHERE business_type='PRODUCT' AND business_id=? AND action_type=?
                """, Integer.class, productId, action);
    }

    private String auditActorType(long productId, String action) {
        return jdbcTemplate.queryForObject("""
                SELECT actor_type FROM audit_logs
                WHERE business_type='PRODUCT' AND business_id=? AND action_type=?
                ORDER BY created_at DESC LIMIT 1
                """, String.class, productId, action);
    }

    private String reservationStatus(long productId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM reservations WHERE product_id=? ORDER BY id DESC LIMIT 1",
                String.class, productId);
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", output)) {
            throw new IOException("PNG writer unavailable");
        }
        return output.toByteArray();
    }

    private static void deleteFiles() throws IOException {
        if (!Files.exists(IMAGE_ROOT)) {
            return;
        }
        try (var paths = Files.walk(IMAGE_ROOT)) {
            paths.sorted(java.util.Comparator.reverseOrder())
                    .filter(path -> !path.equals(IMAGE_ROOT))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // best effort
                        }
                    });
        }
    }

    private record UserContext(long id, String token) {
    }

    private record ProductContext(long id) {
    }
}
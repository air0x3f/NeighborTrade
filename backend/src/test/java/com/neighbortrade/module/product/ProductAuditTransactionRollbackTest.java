package com.neighbortrade.module.product;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.service.AuditLogService;
import com.neighbortrade.module.product.service.ProductAuditService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@ActiveProfiles("test")
class ProductAuditTransactionRollbackTest {

    private static final Path IMAGE_ROOT;

    static {
        try {
            IMAGE_ROOT = Files.createTempDirectory("neighbortrade-stage3-rollback");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void imageRoot(DynamicPropertyRegistry registry) {
        registry.add("neighbortrade.storage.image-root", IMAGE_ROOT::toString);
    }

    @MockitoBean
    private AuditLogService auditLogService;

    @Autowired
    private ProductAuditService productAuditService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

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
    void auditLogFailureRollsBackAuditStatusChange() throws Exception {
        ProductTestFixture fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
        long sellerId = fixture.createUser(com.neighbortrade.module.user.entity.UserStatus.ACTIVE);
        long categoryId = fixture.createCategory(null, "ROLLBACK_" + UUID.randomUUID(), 1, true);
        long productId = fixture.createProduct(sellerId, categoryId, "rollback product",
                AuditStatus.REJECTED, ListingStatus.DRAFT);
        String key = "rollback/" + productId + ".png";
        fixture.createImage(productId, key, "image/png", true, 0);
        Path target = IMAGE_ROOT.resolve(key);
        Files.createDirectories(target.getParent());
        Files.write(target, png());

        doThrow(new DataAccessResourceFailureException("forced audit failure"))
                .when(auditLogService).recordProductSubmitted(anyLong(), anyLong(), anyString());

        try {
            AuthenticatedUser actor = new AuthenticatedUser(sellerId, "seller", "Seller", Set.of("USER"));
            assertThatThrownBy(() -> productAuditService.submit(actor, productId))
                    .isInstanceOf(DataAccessResourceFailureException.class);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT audit_status FROM products WHERE id=?", String.class, productId))
                    .isEqualTo("REJECTED");
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM audit_logs
                    WHERE business_type='PRODUCT' AND business_id=?
                      AND action_type='PRODUCT_SUBMITTED_FOR_AUDIT'
                    """, Integer.class, productId)).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id=?", productId);
            jdbcTemplate.update("DELETE FROM categories WHERE id=?", categoryId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id=?", sellerId);
            jdbcTemplate.update("DELETE FROM users WHERE id=?", sellerId);
            Files.deleteIfExists(target);
        }
    }

    @Test
    void auditFailureDuringApprovalRollsBackDecisionAndStatus() throws Exception {
        ProductTestFixture fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
        long sellerId = fixture.createUser(com.neighbortrade.module.user.entity.UserStatus.ACTIVE);
        long auditorId = fixture.createUser(com.neighbortrade.module.user.entity.UserStatus.ACTIVE);
        long categoryId = fixture.createCategory(null, "APPROVAL_ROLLBACK_" + UUID.randomUUID(), 1, true);
        long productId = fixture.createProduct(sellerId, categoryId, "approval rollback product",
                AuditStatus.PENDING, ListingStatus.DRAFT);
        String key = "approval-rollback/" + productId + ".png";
        fixture.createImage(productId, key, "image/png", true, 0);
        Path target = IMAGE_ROOT.resolve(key);
        Files.createDirectories(target.getParent());
        Files.write(target, png());
        long submissionId = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO audit_logs
                    (id, actor_type, actor_id, action_type, business_type, business_id, summary)
                VALUES (?, 'USER', ?, 'PRODUCT_SUBMITTED_FOR_AUDIT', 'PRODUCT', ?, 'fixture submission')
                """, submissionId, sellerId, productId);

        doThrow(new DataAccessResourceFailureException("forced decision audit failure"))
                .when(auditLogService).recordProductAuditApproved(
                        anyLong(), anyLong(), anyString(), anyString());

        try {
            AuthenticatedUser auditor = new AuthenticatedUser(
                    auditorId, "approval-auditor", "Approval Auditor", Set.of("AUDITOR"));
            assertThatThrownBy(() -> productAuditService.approve(auditor, productId, "approve"))
                    .isInstanceOf(DataAccessResourceFailureException.class);

            assertThat(jdbcTemplate.queryForObject(
                    "SELECT audit_status FROM products WHERE id=?", String.class, productId))
                    .isEqualTo("PENDING");
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM product_audits WHERE product_id=?", Integer.class, productId))
                    .isZero();
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM audit_logs
                    WHERE business_type='PRODUCT' AND business_id=?
                      AND action_type='PRODUCT_AUDIT_APPROVED'
                    """, Integer.class, productId)).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM audit_logs WHERE business_type='PRODUCT' AND business_id=?", productId);
            jdbcTemplate.update("DELETE FROM product_audits WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id=?", productId);
            jdbcTemplate.update("DELETE FROM categories WHERE id=?", categoryId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id IN (?, ?)", sellerId, auditorId);
            jdbcTemplate.update("DELETE FROM users WHERE id IN (?, ?)", sellerId, auditorId);
            Files.deleteIfExists(target);
        }
    }

    private static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", output)) {
            throw new IOException("PNG writer unavailable");
        }
        return output.toByteArray();
    }
}
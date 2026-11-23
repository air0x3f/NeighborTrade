package com.neighbortrade.module.product;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.repository.ProductImageWriteRepository;
import com.neighbortrade.module.product.service.ImageValidationService;
import com.neighbortrade.module.product.service.ProductImageManagementService;
import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class ProductImageFailureCompensationTest {

    private static final Path IMAGE_ROOT;

    static {
        try {
            IMAGE_ROOT = Files.createTempDirectory("neighbortrade-stage2-failure");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void imageRoot(DynamicPropertyRegistry registry) {
        registry.add("neighbortrade.storage.image-root", IMAGE_ROOT::toString);
    }

    @MockitoBean
    private ProductImageWriteRepository imageWriteRepository;

    @Autowired
    private ProductImageManagementService imageManagementService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

    @Autowired
    private ImageValidationService imageValidationService;

    @Autowired
    private ProductImageStorage imageStorage;

    @AfterAll
    static void cleanupRoot() throws IOException {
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
    void databaseFailureAfterFileStoreRemovesTheFile() throws Exception {
        long sellerId = idGenerator.nextId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        jdbcTemplate.update("""
                INSERT INTO users (id, username, email, password_hash, display_name, status)
                VALUES (?, ?, ?, 'fixture-hash', 'Failure User', 'ACTIVE')
                """, sellerId, "failure_" + suffix, "failure_" + suffix + "@example.com");
        long productId = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO products
                    (id, seller_id, category_id, title, description, price, condition_code,
                     province_code, city_code, district_code, location_text,
                     audit_status, listing_status, published_at)
                VALUES (?, ?, 1101, 'Failure product', 'description', 10.00, 'GOOD',
                        '310000', '310100', '310101', 'Shanghai', 'PENDING', 'DRAFT', NULL)
                """, productId, sellerId);

        try {
            when(imageWriteRepository.findByObjectKeyPrefix(
                    org.mockito.ArgumentMatchers.eq(productId), org.mockito.ArgumentMatchers.anyString()))
                    .thenReturn(java.util.List.of());
            when(imageWriteRepository.countByProductId(productId)).thenReturn(0);
            when(imageWriteRepository.nextSortOrder(productId)).thenReturn(0);
            when(imageWriteRepository.hasCover(productId)).thenReturn(false);
            doThrow(new DataAccessResourceFailureException("forced insert failure"))
                    .when(imageWriteRepository).insert(
                            anyLong(), anyLong(), anyString(), nullable(String.class), anyString(),
                            nullable(String.class), anyString(), anyLong(), anyInt(), anyInt(),
                            anyInt(), anyBoolean());

            AuthenticatedUser actor = new AuthenticatedUser(sellerId, "failure", "Failure User", Set.of("USER"));
            MockMultipartFile file = new MockMultipartFile("file", "failure.png",
                    "image/png", png());

            assertThatThrownBy(() -> imageManagementService.upload(
                            actor, productId, UUID.randomUUID().toString(), file))
                    .isInstanceOf(DataAccessResourceFailureException.class);

            try (var files = Files.walk(IMAGE_ROOT)) {
                assertThat(files.filter(Files::isRegularFile).count()).isZero();
            }
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM product_images WHERE product_id = ?", Integer.class, productId))
                    .isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id = ?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", productId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", sellerId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", sellerId);
        }
    }

    @Test
    void reusedFileIsCleanedWhenTheDatabaseInsertFails() throws Exception {
        long sellerId = idGenerator.nextId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        jdbcTemplate.update("""
                INSERT INTO users (id, username, email, password_hash, display_name, status)
                VALUES (?, ?, ?, 'fixture-hash', 'Failure User', 'ACTIVE')
                """, sellerId, "reuse_" + suffix, "reuse_" + suffix + "@example.com");
        long productId = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO products
                    (id, seller_id, category_id, title, description, price, condition_code,
                     province_code, city_code, district_code, location_text,
                     audit_status, listing_status, published_at)
                VALUES (?, ?, 1101, 'Reuse failure product', 'description', 10.00, 'GOOD',
                        '310000', '310100', '310101', 'Shanghai', 'PENDING', 'DRAFT', NULL)
                """, productId, sellerId);
        String idempotencyKey = UUID.randomUUID().toString();
        byte[] imageBytes = png();
        ImageValidationService.ValidatedImage validated = imageValidationService.validate(imageBytes);
        String objectKey = "products/" + productId + "/idem/" + idempotencyKey + "/"
                + validated.sha256() + "." + validated.extension().orElseThrow();
        imageStorage.store(objectKey, validated.bytes());

        try {
            when(imageWriteRepository.findByObjectKeyPrefix(
                    org.mockito.ArgumentMatchers.eq(productId), org.mockito.ArgumentMatchers.anyString()))
                    .thenReturn(java.util.List.of());
            when(imageWriteRepository.countByProductId(productId)).thenReturn(0);
            when(imageWriteRepository.countByObjectKey(productId, objectKey)).thenReturn(0);
            when(imageWriteRepository.nextSortOrder(productId)).thenReturn(0);
            when(imageWriteRepository.hasCover(productId)).thenReturn(false);
            doThrow(new DataAccessResourceFailureException("forced insert failure"))
                    .when(imageWriteRepository).insert(
                            anyLong(), anyLong(), anyString(), nullable(String.class), anyString(),
                            nullable(String.class), anyString(), anyLong(), anyInt(), anyInt(),
                            anyInt(), anyBoolean());

            AuthenticatedUser actor = new AuthenticatedUser(sellerId, "reuse", "Failure User", Set.of("USER"));
            MockMultipartFile file = new MockMultipartFile("file", "reuse.png", "image/png", imageBytes);

            assertThatThrownBy(() -> imageManagementService.upload(
                            actor, productId, idempotencyKey, file))
                    .isInstanceOf(DataAccessResourceFailureException.class);

            assertThat(imageStorage.load("LOCAL", null, objectKey)).isEmpty();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM product_images WHERE product_id = ?", Integer.class, productId))
                    .isZero();
        } finally {
            imageStorage.delete(objectKey);
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id = ?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", productId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", sellerId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", sellerId);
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
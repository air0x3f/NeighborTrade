package com.neighbortrade.module.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.RoleRepository;
import com.neighbortrade.module.product.service.ProductImageCleanupService;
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
import java.time.LocalDateTime;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductImageManagementIntegrationTest {

    private static final Path IMAGE_ROOT;
    private static final byte[] PNG;
    private static final byte[] JPEG;

    static {
        try {
            IMAGE_ROOT = Files.createTempDirectory("neighbortrade-stage2-images");
            PNG = imageBytes("png");
            JPEG = imageBytes("jpeg");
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

    @Autowired
    private ProductImageCleanupService imageCleanupService;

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
            jdbcTemplate.update("DELETE FROM product_images WHERE product_id=?", productId);
            jdbcTemplate.update("DELETE FROM reservations WHERE product_id=?", productId);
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
    void unauthenticatedUploadReturns401() throws Exception {
        ProductContext product = product();
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", PNG);

        mockMvc.perform(multipart("/api/my/products/{id}/images", product.id()).file(file))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userWithoutUserRoleCannotUpload() throws Exception {
        UserContext owner = user(false);
        ProductContext product = product(owner);
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", PNG);

        upload(product.id(), owner.token(), file)
                .andExpect(status().isForbidden());
    }

    @Test
    void nonOwnerCannotUploadListOrDelete() throws Exception {
        UserContext owner = user(true);
        UserContext other = user(true);
        ProductContext product = product(owner);
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", PNG);

        upload(product.id(), other.token(), file).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/my/products/{id}/images", product.id())
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden());

        long imageId = uploadId(product.id(), owner.token(), PNG, "png");
        mockMvc.perform(delete("/api/my/products/{id}/images/{imageId}", product.id(), imageId)
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void missingProductReturns404AndValidPngAndJpegUpload() throws Exception {
        UserContext owner = user(true);
        upload(999999999L, owner.token(),
                new MockMultipartFile("file", "a.png", "image/png", PNG))
                .andExpect(status().isNotFound());

        ProductContext pngProduct = product(owner);
        MvcResult pngResult = upload(pngProduct.id(), owner.token(),
                new MockMultipartFile("file", "a.png", "image/png", PNG))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mimeType").value("image/png"))
                .andReturn();
        JsonNode pngBody = objectMapper.readTree(pngResult.getResponse().getContentAsString());
        assertThat(pngBody.path("data").path("cover").asBoolean()).isTrue();
        assertThat(pngBody.path("data").path("imageUrl").asText()).startsWith("/api/products/");
        assertThat(pngBody.path("data").path("previewUrl").asText())
                .isEqualTo("/api/my/products/" + pngProduct.id() + "/images/"
                        + pngBody.path("data").path("id").asLong() + "/content");

        ProductContext jpegProduct = product(owner);
        upload(jpegProduct.id(), owner.token(),
                new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mimeType").value("image/jpeg"));

        assertThat(auditCount(pngProduct.id(), "PRODUCT_IMAGE_UPLOADED")).isEqualTo(1);
    }

    @Test
    void emptySvgGifForgedMimeAndDamagedImagesAreRejected() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);

        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "empty.png", "image/png", new byte[0]))
                .andExpect(status().isBadRequest());
        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "x.svg", "image/svg+xml",
                        "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes()))
                .andExpect(status().isBadRequest());
        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "x.gif", "image/gif",
                        new byte[]{0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x00}))
                .andExpect(status().isBadRequest());
        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "fake.jpg", "image/jpeg", PNG))
                .andExpect(status().isBadRequest());

        byte[] damaged = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2};
        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "damaged.png", "image/png", damaged))
                .andExpect(status().isBadRequest());

        assertThat(imageCount(product.id())).isZero();
    }

    @Test
    void oversizedFileAndTooManyImagesAreRejected() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);

        byte[] oversized = new byte[(10 * 1024 * 1024) + 1];
        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "large.png", "image/png", oversized))
                .andExpect(status().is4xxClientError());

        for (int i = 0; i < 9; i++) {
            fixture.createImage(product.id(), "seed/" + product.id() + "/" + i + ".png",
                    "image/png", i == 0, i);
        }
        upload(product.id(), owner.token(),
                new MockMultipartFile("file", "tenth.png", "image/png", PNG))
                .andExpect(status().isConflict());
        assertThat(imageCount(product.id())).isEqualTo(9);
    }

    @Test
    void coverReorderDeleteAndAutomaticCoverPromotion() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        long first = uploadId(product.id(), owner.token(), PNG, "png");
        long second = uploadId(product.id(), owner.token(), PNG, "png");
        long third = uploadId(product.id(), owner.token(), PNG, "png");

        mockMvc.perform(put("/api/my/products/{id}/images/{imageId}/cover", product.id(), second)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk());
        assertThat(coverIds(product.id())).containsExactly(second);

        mockMvc.perform(put("/api/my/products/{id}/images/order", product.id())
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType("application/json")
                        .content("{\"imageIds\":[" + third + "," + first + "," + second + "]}"))
                .andExpect(status().isOk());
        assertThat(sortOrder(product.id(), third)).isZero();
        assertThat(sortOrder(product.id(), first)).isEqualTo(1);
        assertThat(sortOrder(product.id(), second)).isEqualTo(2);
        assertThat(coverIds(product.id())).containsExactly(second);

        String secondKey = objectKey(second);
        mockMvc.perform(delete("/api/my/products/{id}/images/{imageId}", product.id(), second)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk());
        assertThat(coverIds(product.id())).containsExactly(third);
        assertThat(Files.exists(IMAGE_ROOT.resolve(secondKey))).isFalse();

        assertThat(auditCount(product.id(), "PRODUCT_IMAGE_COVER_CHANGED")).isEqualTo(1);
        assertThat(auditCount(product.id(), "PRODUCT_IMAGE_REORDERED")).isEqualTo(1);
        assertThat(auditCount(product.id(), "PRODUCT_IMAGE_DELETED")).isEqualTo(1);
    }

    @Test
    void cleanupKeepsAFileThatIsStillReferencedByProductImages() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        long imageId = uploadId(product.id(), owner.token(), PNG, "png");
        String key = objectKey(imageId);

        imageCleanupService.deleteIfUnreferenced(owner.id(), product.id(), key, "test cleanup");

        assertThat(imageCount(product.id())).isEqualTo(1);
        assertThat(Files.exists(IMAGE_ROOT.resolve(key))).isTrue();
    }

    @Test
    void deletingLastImageLeavesNoCoverAndRemovesFile() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        long imageId = uploadId(product.id(), owner.token(), PNG, "png");
        String key = objectKey(imageId);

        mockMvc.perform(delete("/api/my/products/{id}/images/{imageId}", product.id(), imageId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk());

        assertThat(imageCount(product.id())).isZero();
        assertThat(coverIds(product.id())).isEmpty();
        assertThat(Files.exists(IMAGE_ROOT.resolve(key))).isFalse();
    }

    @Test
    void imageFromAnotherProductCannotBeCoveredOrDeleted() throws Exception {
        UserContext owner = user(true);
        ProductContext first = product(owner);
        ProductContext second = product(owner);
        long imageId = uploadId(first.id(), owner.token(), PNG, "png");

        mockMvc.perform(put("/api/my/products/{id}/images/{imageId}/cover", second.id(), imageId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/my/products/{id}/images/{imageId}", second.id(), imageId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void reorderRejectsDuplicatesAndForeignImages() throws Exception {
        UserContext owner = user(true);
        ProductContext first = product(owner);
        ProductContext second = product(owner);
        long firstImage = uploadId(first.id(), owner.token(), PNG, "png");
        long secondImage = uploadId(first.id(), owner.token(), PNG, "png");
        long foreign = uploadId(second.id(), owner.token(), PNG, "png");

        mockMvc.perform(put("/api/my/products/{id}/images/order", first.id())
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType("application/json")
                        .content("{\"imageIds\":[" + firstImage + "," + firstImage + "]}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/my/products/{id}/images/order", first.id())
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType("application/json")
                        .content("{\"imageIds\":[" + firstImage + "," + foreign + "]}"))
                .andExpect(status().isBadRequest());

        assertThat(imageCount(second.id())).isEqualTo(1);
        assertThat(secondImage).isPositive();
    }

    @Test
    void concurrentUploadsOnSameProductAreSerializedByTheProductLock() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(multipart("/api/my/products/{id}/images", product.id())
                                    .file(new MockMultipartFile("file", "concurrent-" + index + ".png",
                                            "image/png", PNG))
                                    .header("Authorization", "Bearer " + owner.token())
                                    .header("Idempotency-Key", UUID.randomUUID().toString()))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            assertThat(futures.get(0).get(15, TimeUnit.SECONDS)).isEqualTo(201);
            assertThat(futures.get(1).get(15, TimeUnit.SECONDS)).isEqualTo(201);
        } finally {
            pool.shutdownNow();
        }

        assertThat(imageCount(product.id())).isEqualTo(2);
        List<Integer> sorts = jdbcTemplate.queryForList(
                "SELECT sort_order FROM product_images WHERE product_id=? ORDER BY sort_order",
                Integer.class, product.id());
        assertThat(sorts).containsExactly(0, 1);
        assertThat(coverIds(product.id())).hasSize(1);
        assertThat(auditCount(product.id(), "PRODUCT_IMAGE_UPLOADED")).isEqualTo(2);
    }

    @Test
    void idempotencyKeyReplaysSameImageAndRejectsDifferentContent() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        String key = UUID.randomUUID().toString();
        MockMultipartFile png = new MockMultipartFile("file", "retry.png", "image/png", PNG);

        MvcResult first = upload(product.id(), owner.token(), key, png)
                .andExpect(status().isCreated())
                .andReturn();
        long firstId = objectMapper.readTree(first.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        MvcResult replay = upload(product.id(), owner.token(), key, png)
                .andExpect(status().isOk())
                .andReturn();
        long replayId = objectMapper.readTree(replay.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        assertThat(replayId).isEqualTo(firstId);
        assertThat(imageCount(product.id())).isEqualTo(1);
        assertThat(auditCount(product.id(), "PRODUCT_IMAGE_UPLOADED")).isEqualTo(1);

        String objectKey = objectKey(firstId);
        assertThat(objectKey).contains("/idem/" + key + "/");

        upload(product.id(), owner.token(), key,
                new MockMultipartFile("file", "different.jpg", "image/jpeg", JPEG))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertThat(imageCount(product.id())).isEqualTo(1);
    }

    @Test
    void retryCanReuseAnAlreadyWrittenFileWhenTheDatabaseRowIsMissing() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        String key = UUID.randomUUID().toString();
        MockMultipartFile file = new MockMultipartFile("file", "orphan.png", "image/png", PNG);
        long firstId = objectMapper.readTree(upload(product.id(), owner.token(), key, file)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();
        String keyPath = objectKey(firstId);
        jdbcTemplate.update("DELETE FROM product_images WHERE id=?", firstId);
        assertThat(Files.exists(IMAGE_ROOT.resolve(keyPath))).isTrue();

        long retriedId = objectMapper.readTree(upload(product.id(), owner.token(), key, file)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();
        assertThat(retriedId).isNotEqualTo(firstId);
        assertThat(imageCount(product.id())).isEqualTo(1);
        assertThat(Files.exists(IMAGE_ROOT.resolve(keyPath))).isTrue();
    }

    @Test
    void idempotencyKeyMustBePresentAndUuid() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        MockMultipartFile file = new MockMultipartFile("file", "missing-key.png", "image/png", PNG);

        mockMvc.perform(multipart("/api/my/products/{id}/images", product.id())
                        .file(file)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isBadRequest());

        upload(product.id(), owner.token(), "not-a-uuid", file)
                .andExpect(status().isBadRequest());
        assertThat(imageCount(product.id())).isZero();
    }

    @Test
    void concurrentSameIdempotencyKeyCreatesOnlyOneImage() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        String key = UUID.randomUUID().toString();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(multipart("/api/my/products/{id}/images", product.id())
                                    .file(new MockMultipartFile("file", "same-" + index + ".png",
                                            "image/png", PNG))
                                    .header("Authorization", "Bearer " + owner.token())
                                    .header("Idempotency-Key", key))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = List.of(
                    futures.get(0).get(15, TimeUnit.SECONDS),
                    futures.get(1).get(15, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(imageCount(product.id())).isEqualTo(1);
        assertThat(auditCount(product.id(), "PRODUCT_IMAGE_UPLOADED")).isEqualTo(1);
    }

    @Test
    void ownerCanPreviewPendingDraftImageButPublicEndpointCannot() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        MvcResult upload = upload(product.id(), owner.token(),
                new MockMultipartFile("file", "preview.png", "image/png", PNG))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(upload.getResponse().getContentAsString());
        long imageId = body.path("data").path("id").asLong();
        String previewUrl = body.path("data").path("previewUrl").asText();
        assertThat(previewUrl).isEqualTo(
                "/api/my/products/" + product.id() + "/images/" + imageId + "/content");

        mockMvc.perform(get(previewUrl)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"));

        mockMvc.perform(get("/api/my/products/{id}/images", product.id())
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].previewUrl").value(previewUrl));

        mockMvc.perform(get("/api/products/{id}/images/{imageId}", product.id(), imageId))
                .andExpect(status().isNotFound());
    }

    @Test
    void managementPreviewEnforcesOwnershipAndMembership() throws Exception {
        UserContext owner = user(true);
        UserContext other = user(true);
        ProductContext product = product(owner);
        ProductContext another = product(owner);
        long imageId = uploadId(product.id(), owner.token(), PNG, "png");

        mockMvc.perform(get("/api/my/products/{id}/images/{imageId}/content", product.id(), imageId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/my/products/{id}/images/{imageId}/content", product.id(), imageId)
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/my/products/{id}/images/{imageId}/content", another.id(), imageId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/my/products/{id}/images/{imageId}/content", 999999999L, imageId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void publishedProductPublicImageEndpointStillWorks() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        long imageId = uploadId(product.id(), owner.token(), PNG, "png");
        jdbcTemplate.update("UPDATE products SET audit_status='APPROVED', listing_status='LISTED' WHERE id=?",
                product.id());

        mockMvc.perform(get("/api/products/{id}/images/{imageId}", product.id(), imageId))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"));
    }

    @Test
    void imageChangeResetsApprovedStatusAndUpdatesProductTimestamp() throws Exception {
        UserContext owner = user(true);
        ProductContext product = product(owner);
        jdbcTemplate.update("""
                UPDATE products SET audit_status='APPROVED', listing_status='DRAFT',
                       updated_at='2000-01-01 00:00:00.000'
                WHERE id=?
                """, product.id());

        uploadId(product.id(), owner.token(), PNG, "png");

        String auditStatus = jdbcTemplate.queryForObject(
                "SELECT audit_status FROM products WHERE id=?", String.class, product.id());
        LocalDateTime updatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM products WHERE id=?", LocalDateTime.class, product.id());
        assertThat(auditStatus).isEqualTo("PENDING");
        assertThat(updatedAt).isAfter(LocalDateTime.of(2000, 1, 1, 0, 0, 0));
    }

    @Test
    void imageMutationsAreBlockedForListedProductAndActiveReservation() throws Exception {
        UserContext owner = user(true);
        UserContext buyer = user(true);
        ProductContext listed = product(owner);
        jdbcTemplate.update("UPDATE products SET listing_status='LISTED', audit_status='APPROVED' WHERE id=?",
                listed.id());
        upload(listed.id(), owner.token(),
                new MockMultipartFile("file", "blocked.png", "image/png", PNG))
                .andExpect(status().isConflict());

        ProductContext reserved = product(owner);
        jdbcTemplate.update("UPDATE products SET listing_status='LISTED', audit_status='APPROVED' WHERE id=?",
                reserved.id());
        fixture.createReservation(reserved.id(), buyer.id(), owner.id(),
                com.neighbortrade.common.contract.ReservationStatus.PENDING);
        upload(reserved.id(), owner.token(),
                new MockMultipartFile("file", "blocked2.png", "image/png", PNG))
                .andExpect(status().isConflict());
    }

    private ProductContext product() {
        return product(user(true));
    }

    private ProductContext product(UserContext owner) {
        long categoryId = fixture.createCategory(null, unique("IMG_CAT"), 1, true);
        long productId = fixture.createProduct(owner.id(), categoryId, unique("image-product"),
                AuditStatus.PENDING, ListingStatus.DRAFT);
        categoryIds.add(categoryId);
        productIds.add(productId);
        return new ProductContext(productId, owner);
    }

    private UserContext user(boolean withUserRole) {
        UserEntity user = new UserEntity();
        user.setId(idGenerator.nextId());
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        user.setUsername("img_" + suffix);
        user.setEmail("img_" + suffix + "@example.com");
        user.setPasswordHash(passwordEncoder.encode("Password123!"));
        user.setDisplayName("Image Test User");
        user.setStatus(UserStatus.ACTIVE);
        if (withUserRole) {
            user.addRole(roleRepository.findByRoleCode("USER").orElseThrow());
        }
        userRepository.saveAndFlush(user);
        userIds.add(user.getId());
        return new UserContext(user.getId(), jwtService.createAccessToken(user.getId(),
                withUserRole ? Set.of("USER") : Set.of()));
    }

    private org.springframework.test.web.servlet.ResultActions upload(long productId,
                                                                     String token,
                                                                     MockMultipartFile file) throws Exception {
        return upload(productId, token, UUID.randomUUID().toString(), file);
    }

    private org.springframework.test.web.servlet.ResultActions upload(long productId,
                                                                     String token,
                                                                     String idempotencyKey,
                                                                     MockMultipartFile file) throws Exception {
        return mockMvc.perform(multipart("/api/my/products/{id}/images", productId)
                .file(file)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey));
    }

    private long uploadId(long productId, String token, byte[] bytes, String extension) throws Exception {
        MvcResult result = upload(productId, token, new MockMultipartFile(
                        "file", "image." + extension,
                        "png".equals(extension) ? "image/png" : "image/jpeg", bytes))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private int imageCount(long productId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_images WHERE product_id=?", Integer.class, productId);
    }

    private int auditCount(long productId, String action) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM audit_logs
                WHERE business_type='PRODUCT' AND business_id=? AND action_type=?
                """, Integer.class, productId, action);
    }

    private List<Long> coverIds(long productId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM product_images WHERE product_id=? AND is_cover=1 ORDER BY id",
                Long.class, productId);
    }

    private int sortOrder(long productId, long imageId) {
        return jdbcTemplate.queryForObject(
                "SELECT sort_order FROM product_images WHERE id=? AND product_id=?",
                Integer.class, imageId, productId);
    }

    private String objectKey(long imageId) {
        return jdbcTemplate.queryForObject(
                "SELECT object_key FROM product_images WHERE id=?", String.class, imageId);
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

    private static byte[] imageBytes(String format) throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFF0000);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, output)) {
            throw new IOException("No writer for " + format);
        }
        return output.toByteArray();
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private record UserContext(long id, String token) {
    }

    private record ProductContext(long id, UserContext owner) {
    }
}
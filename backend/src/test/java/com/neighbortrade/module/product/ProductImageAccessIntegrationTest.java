package com.neighbortrade.module.product;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductImageAccessIntegrationTest {

    private static final Path IMAGE_ROOT;
    private static final byte[] PNG_BYTES;
    private static final byte[] JPEG_BYTES;

    static {
        try {
            IMAGE_ROOT = Files.createTempDirectory("neighbortrade-stage0-images");
            PNG_BYTES = encodedImage("png");
            JPEG_BYTES = encodedImage("jpeg");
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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

    private ProductTestFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
    }

    @AfterAll
    static void cleanup() throws IOException {
        if (Files.exists(IMAGE_ROOT)) {
            try (var paths = Files.walk(IMAGE_ROOT)) {
                paths.sorted(java.util.Comparator.reverseOrder())
                        .forEach(path -> {
                            try {
                                Files.deleteIfExists(path);
                            } catch (IOException ignored) {
                                // best-effort test cleanup
                            }
                        });
            }
        }
    }

    @Test
    void publicAndReservedProductsCanServeImages() throws Exception {
        FixtureData data = visibleProductWithImage(PNG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control",
                        org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(content().bytes(PNG_BYTES));
    }

    @Test
    void validJpegIsServedWithJpegMime() throws Exception {
        FixtureData data = visibleProductWithImage(JPEG_BYTES, "image/jpeg");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(JPEG_BYTES));
    }

    @Test
    void reservedProductImageIsPubliclyAccessible() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("RESERVED_IMAGE_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("reserved-image"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        fixture.createReservation(product, buyer, seller, ReservationStatus.PENDING);
        long imageId = createImageFile(product, PNG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, imageId))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PNG_BYTES));
    }

    @Test
    void delistedProductImageIsNotAccessible() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("DELISTED_IMAGE_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("delisted-image"),
                AuditStatus.APPROVED, ListingStatus.DELISTED);
        long imageId = createImageFile(product, PNG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, imageId))
                .andExpect(status().isNotFound());
    }

    @Test
    void completedReservationWithListedProductHidesImage() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("COMPLETED_IMAGE_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("completed-image"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        fixture.createReservation(product, buyer, seller, ReservationStatus.COMPLETED);
        long imageId = createImageFile(product, PNG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, imageId))
                .andExpect(status().isNotFound());
    }

    @Test
    void databaseMimeForgedAsGifForPngContentIsRejected() throws Exception {
        FixtureData data = visibleProductWithImage(PNG_BYTES, "image/gif");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void jpegContentDeclaredAsPngIsRejected() throws Exception {
        FixtureData data = visibleProductWithImage(JPEG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void pngContentDeclaredAsJpegIsRejected() throws Exception {
        FixtureData data = visibleProductWithImage(PNG_BYTES, "image/jpeg");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void svgIsRejected() throws Exception {
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        FixtureData data = visibleProductWithImage(svg, "image/svg+xml");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void gifIsRejected() throws Exception {
        byte[] gif = new byte[]{0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00};
        FixtureData data = visibleProductWithImage(gif, "image/gif");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void arbitraryBinaryIsRejected() throws Exception {
        byte[] binary = new byte[]{0x00, 0x01, 0x02, 0x03, 0x04};
        FixtureData data = visibleProductWithImage(binary, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void oversizedImageIsRejected() throws Exception {
        byte[] oversized = new byte[(10 * 1024 * 1024) + 1];
        oversized[0] = (byte) 0x89;
        oversized[1] = 0x50;
        oversized[2] = 0x4E;
        oversized[3] = 0x47;
        oversized[4] = 0x0D;
        oversized[5] = 0x0A;
        oversized[6] = 0x1A;
        oversized[7] = 0x0A;
        FixtureData data = visibleProductWithImage(oversized, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}",
                        data.productId(), data.imageId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void objectKeyTraversalCannotReadOutsideTheConfiguredRoot() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("TRAVERSAL_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("traversal"),
                AuditStatus.APPROVED, ListingStatus.LISTED);

        Path outside = IMAGE_ROOT.getParent().resolve("stage0-outside-" + UUID.randomUUID() + ".png");
        Files.write(outside, PNG_BYTES);
        long imageId = fixture.createImage(product, "../" + outside.getFileName(), "image/png", true);

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, imageId))
                .andExpect(status().isNotFound());
        Files.deleteIfExists(outside);
    }

    @Test
    void bannedSellerImageIsNotAccessible() throws Exception {
        long seller = fixture.createUser(UserStatus.BANNED);
        long category = fixture.createCategory(null, unique("BANNED_IMAGE_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("banned-image"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        long imageId = createImageFile(product, PNG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, imageId))
                .andExpect(status().isNotFound());
    }

    @Test
    void inactiveCategoryImageIsNotAccessible() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long inactiveParent = fixture.createCategory(null, unique("IMAGE_INACTIVE"), 1, false);
        long activeChild = fixture.createCategory(inactiveParent, unique("IMAGE_CHILD"), 1, true);
        long product = fixture.createProduct(seller, activeChild, unique("inactive-image"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        long imageId = createImageFile(product, PNG_BYTES, "image/png");

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, imageId))
                .andExpect(status().isNotFound());
    }

    @Test
    void missingImageReturnsUniformNotFound() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("MISSING_IMAGE_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("missing-image"),
                AuditStatus.APPROVED, ListingStatus.LISTED);

        mockMvc.perform(get("/api/products/{productId}/images/{imageId}", product, 999999999L))
                .andExpect(status().isNotFound());
    }

    private FixtureData visibleProductWithImage(byte[] bytes, String declaredMime) throws IOException {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("IMAGE_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("image-product"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        long imageId = createImageFile(product, bytes, declaredMime);
        return new FixtureData(product, imageId);
    }

    private long createImageFile(long productId, byte[] bytes, String mimeType) throws IOException {
        String key = "images/" + UUID.randomUUID() + extensionFor(mimeType);
        Path target = IMAGE_ROOT.resolve(key);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
        return fixture.createImage(productId, key, mimeType, true);
    }

    private static String extensionFor(String mimeType) {
        return "image/jpeg".equals(mimeType) ? ".jpg" : ".png";
    }

    private static byte[] encodedImage(String format) throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFF0000);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, output)) {
            throw new IOException("No ImageIO writer for " + format);
        }
        return output.toByteArray();
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private record FixtureData(long productId, long imageId) {
    }
}
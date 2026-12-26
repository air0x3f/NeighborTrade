package com.neighbortrade.module.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductPublicApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

    private ProductTestFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
    }

    @Test
    void defaultListReturnsOnlyFreePublicProducts() throws Exception {
        FixtureData data = fixtureWithFreeAndReserved();

        JsonNode body = list("?size=50&categoryId=" + data.categoryId());
        List<Long> ids = contentIds(body);
        assertThat(ids).contains(data.freeProductId());
        assertThat(ids).doesNotContain(data.reservedProductId());
    }

    @Test
    void availabilityReservedReturnsOnlyReservedProducts() throws Exception {
        FixtureData data = fixtureWithFreeAndReserved();

        List<Long> reserved = contentIds(list(
                "?size=50&categoryId=" + data.categoryId() + "&availability=RESERVED"));
        assertThat(reserved).containsExactly(data.reservedProductId());

        List<Long> all = contentIds(list(
                "?size=50&categoryId=" + data.categoryId() + "&availability=ALL"));
        assertThat(all).contains(data.freeProductId(), data.reservedProductId());
    }

    @Test
    void freeProductDetailIsPublicAndDoesNotExposeReservationPrivateData() throws Exception {
        FixtureData data = fixtureWithFreeAndReserved();

        mockMvc.perform(get("/api/products/{id}", data.freeProductId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(data.freeProductId()))
                .andExpect(jsonPath("$.data.availability").value("FREE"))
                .andExpect(jsonPath("$.data.title").value(data.freeTitle()))
                .andExpect(jsonPath("$.data.auditStatus").doesNotExist())
                .andExpect(jsonPath("$.data.listingStatus").doesNotExist())
                .andExpect(jsonPath("$.data.auditorId").doesNotExist())
                .andExpect(jsonPath("$.data.auditNote").doesNotExist())
                .andExpect(jsonPath("$.data.buyerId").doesNotExist())
                .andExpect(jsonPath("$.data.requestMessage").doesNotExist())
                .andExpect(jsonPath("$.data.seller.email").doesNotExist())
                .andExpect(jsonPath("$.data.seller.phone").doesNotExist());
    }

    @Test
    void reservedProductDetailIsPublicAndExplicitlyReserved() throws Exception {
        FixtureData data = fixtureWithFreeAndReserved();
        jdbcTemplate.update("UPDATE reservations SET request_message = ? WHERE product_id = ?",
                "SECRET_BUYER_MESSAGE", data.reservedProductId());

        MvcResult result = mockMvc.perform(get("/api/products/{id}", data.reservedProductId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(data.reservedProductId()))
                .andExpect(jsonPath("$.data.availability").value("RESERVED"))
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertThat(response).doesNotContain("SECRET_BUYER_MESSAGE");
        assertThat(response).doesNotContain("auditNote");
        assertThat(response).doesNotContain("buyerId");
    }

    @Test
    void completedReservationWithListedProductIsExcludedAsCorruptData() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("COMPLETED_LISTED_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("completed-listed"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        fixture.createReservation(product, buyer, seller, ReservationStatus.COMPLETED);

        assertThat(contentIds(list("?size=50&categoryId=" + category))).doesNotContain(product);
        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isNotFound());
    }

    @Test
    void completedReservationWithSoldProductIsNotPublic() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("COMPLETED_SOLD_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("completed-sold"),
                AuditStatus.APPROVED, ListingStatus.SOLD);
        fixture.createReservation(product, buyer, seller, ReservationStatus.COMPLETED);

        assertThat(contentIds(list("?size=50&categoryId=" + category))).doesNotContain(product);
        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelledReservationWithListedProductIsFreeAndPublic() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("CANCELLED_LISTED_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("cancelled-listed"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        fixture.createReservation(product, buyer, seller, ReservationStatus.CANCELLED);

        assertThat(contentIds(list("?size=50&categoryId=" + category))).containsExactly(product);
        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("FREE"));
    }

    @Test
    void acceptedReservationWithListedProductIsReservedAndPublic() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("ACCEPTED_LISTED_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("accepted-listed"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        fixture.createReservation(product, buyer, seller, ReservationStatus.ACCEPTED);

        assertThat(contentIds(list("?size=50&categoryId=" + category
                + "&availability=RESERVED"))).containsExactly(product);
        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("RESERVED"));
    }

    @Test
    void soldProductDetailIsUniformlyNotFound() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("SOLD_CAT"), 1, true);
        long product = fixture.createProduct(
                seller, category, unique("sold"), AuditStatus.APPROVED, ListingStatus.SOLD);

        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void hiddenAuditAndListingStatesAreNotListedOrVisible() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("HIDDEN_CAT"), 1, true);
        List<Long> hidden = new ArrayList<>();
        hidden.add(fixture.createProduct(seller, category, unique("pending"),
                AuditStatus.PENDING, ListingStatus.DRAFT));
        hidden.add(fixture.createProduct(seller, category, unique("rejected"),
                AuditStatus.REJECTED, ListingStatus.DRAFT));
        hidden.add(fixture.createProduct(seller, category, unique("delisted"),
                AuditStatus.APPROVED, ListingStatus.DELISTED));
        hidden.add(fixture.createProduct(seller, category, unique("draft"),
                AuditStatus.APPROVED, ListingStatus.DRAFT));

        List<Long> listed = contentIds(list("?size=50&categoryId=" + category));
        assertThat(listed).doesNotContainAnyElementsOf(hidden);
        for (Long id : hidden) {
            mockMvc.perform(get("/api/products/{id}", id))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void bannedSellerProductsAreHiddenFromListAndDetail() throws Exception {
        long seller = fixture.createUser(UserStatus.BANNED);
        long category = fixture.createCategory(null, unique("BANNED_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("banned"),
                AuditStatus.APPROVED, ListingStatus.LISTED);

        assertThat(contentIds(list("?size=50&categoryId=" + category))).doesNotContain(product);
        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isNotFound());
    }

    @Test
    void inactiveCategoryAndChildOfInactiveCategoryAreHidden() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long inactive = fixture.createCategory(null, unique("INACTIVE_PARENT"), 1, false);
        long activeChild = fixture.createCategory(inactive, unique("ACTIVE_CHILD"), 1, true);
        long product = fixture.createProduct(seller, activeChild, unique("inactive-cat"),
                AuditStatus.APPROVED, ListingStatus.LISTED);

        assertThat(contentIds(list("?size=50&categoryId=" + activeChild))).doesNotContain(product);
        mockMvc.perform(get("/api/products/{id}", product))
                .andExpect(status().isNotFound());
    }

    @Test
    void keywordCategoryConditionAndRegionFiltersWork() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("FILTER_CAT"), 1, true);
        long product = fixture.createProduct(seller, category, unique("Stage0Camera"),
                AuditStatus.APPROVED, ListingStatus.LISTED);

        List<Long> byKeyword = contentIds(list("?size=50&categoryId=" + category
                + "&keyword=Stage0Camera"));
        assertThat(byKeyword).containsExactly(product);

        assertThat(contentIds(list("?size=50&categoryId=" + category
                + "&conditionCode=GOOD&provinceCode=310000&cityCode=310100")))
                .containsExactly(product);
        assertThat(contentIds(list("?size=50&categoryId=" + category
                + "&conditionCode=NEW"))).isEmpty();
    }

    @Test
    void invalidQueryParametersReturnValidationErrors() throws Exception {
        mockMvc.perform(get("/api/products").param("availability", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/products").param("size", "51"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("conditionCode", "MINT"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("provinceCode", "abc"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("page", "abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void publicProductWithoutCategorySafetyIsNotFound() throws Exception {
        mockMvc.perform(get("/api/products/{id}", 999999999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void sellerShelfExcludesCurrentPendingDelistedReservedAndOtherSellers() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("SHELF"), 1, true);
        long current = listed(seller, category);
        long first = listed(seller, category);
        long second = listed(seller, category);
        long third = listed(seller, category);
        long pending = fixture.createProduct(seller, category, unique("pending"), AuditStatus.PENDING, ListingStatus.DRAFT);
        long delisted = fixture.createProduct(seller, category, unique("delisted"), AuditStatus.APPROVED, ListingStatus.DELISTED);
        long reserved = listed(seller, category);
        fixture.createReservation(reserved, buyer, seller, ReservationStatus.PENDING);
        long unrelated = listed(buyer, category);

        JsonNode response = list("?sellerId=" + seller + "&excludeProductId=" + current);
        assertThat(contentIds(response)).doesNotContain(current, pending, delisted, reserved, unrelated)
                .containsExactly(third, second, first);
        assertThat(response.at("/data/totalElements").asLong()).isEqualTo(3);
    }

    @Test
    void onlyListingLeavesEmptyShelfAndExclusionPrecedesLimit() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("SIX"), 1, true);
        long only = listed(seller, category);
        assertThat(contentIds(list("?sellerId=" + seller + "&excludeProductId=" + only))).isEmpty();
        List<Long> others = new ArrayList<>();
        for (int i = 0; i < 6; i++) others.add(0, listed(seller, category));
        long newest = listed(seller, category);
        JsonNode shelf = list("?sellerId=" + seller + "&size=20&excludeProductId=" + newest);
        assertThat(contentIds(shelf)).containsExactlyElementsOf(others);
        assertThat(shelf.at("/data/size").asInt()).isEqualTo(6);
        assertThat(contentIds(list("?categoryId=" + category))).hasSize(8);
    }

    @Test
    void invalidSellerAndExclusionFiltersAreRejected() throws Exception {
        for (String query : List.of("sellerId=0", "sellerId=1&excludeProductId=-1", "excludeProductId=1")) {
            mockMvc.perform(get("/api/products?" + query)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void sellerRatingsMatchOnBothEndpointsAndExcludePurchasesAndUnratedSalesFromAverage() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("RATING"), 1, true);
        long item = listed(seller, category);
        for (int stars : List.of(5, 5, 5, 5, 3)) sale(seller, buyer, category, stars);
        sale(buyer, seller, category, 1);
        for (JsonNode product : bothViews(item, seller)) {
            assertThat(product.required("sellerCompletedCount").asInt()).isEqualTo(5);
            assertThat(product.required("sellerAverageRating").asDouble()).isEqualTo(4.6);
            assertThat(product.required("sellerPositiveRate").asInt()).isEqualTo(80);
        }
        sale(seller, buyer, category, null);
        sale(seller, buyer, category, 4);
        for (JsonNode product : bothViews(item, seller)) {
            assertThat(product.required("sellerCompletedCount").asInt()).isEqualTo(7);
            assertThat(product.required("sellerAverageRating").asDouble()).isEqualTo(4.5);
            assertThat(product.required("sellerPositiveRate").asInt()).isEqualTo(83);
        }
    }

    @Test
    void missingReviewsStayUnratedAndHalfPercentRoundsUp() throws Exception {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("UNRATED"), 1, true);
        long item = listed(seller, category);
        for (int count = 0; count < 2; count++) {
            for (JsonNode product : bothViews(item, seller)) {
                assertThat(product.required("sellerCompletedCount").asInt()).isEqualTo(count);
                assertThat(product.path("sellerAverageRating").isNumber()).isFalse();
                assertThat(product.path("sellerPositiveRate").isNumber()).isFalse();
            }
            if (count == 0) sale(seller, buyer, category, null);
        }
        for (int stars : List.of(4, 3, 3, 3, 3, 3, 3, 3)) sale(seller, buyer, category, stars);
        for (JsonNode product : bothViews(item, seller)) {
            assertThat(product.required("sellerPositiveRate").asInt()).isEqualTo(13);
        }
    }

    @Test
    void twentyDistinctSellersUseTheSameNumberOfSelectsAsOne() throws Exception {
        long category = fixture.createCategory(null, unique("QUERY_COUNT"), 1, true);
        for (int i = 0; i < 20; i++) listed(fixture.createUser(UserStatus.ACTIVE), category);
        String filter = "?categoryId=" + category + "&size=";
        long before = selects();
        assertThat(contentIds(list(filter + "1"))).hasSize(1);
        long afterOne = selects();
        assertThat(contentIds(list(filter + "20"))).hasSize(20);
        long afterTwenty = selects();
        assertThat(afterOne - before).isPositive();
        assertThat(afterTwenty - afterOne).isEqualTo(afterOne - before);
        System.out.printf("Public products: 1 item = %d SELECTs, 20 items = %d SELECTs%n",
                afterOne - before, afterTwenty - afterOne);
    }

    // MockMvc and JdbcTemplate share the real transaction-bound MySQL connection.
    @Test
    void shortPagesSkipOneSelectButPastEndStillReportsExactTotal() throws Exception {
        long category = fixture.createCategory(null, unique("SHORT"), 1, true);
        long seller = fixture.createUser(UserStatus.ACTIVE);
        for (int i=0;i<3;i++) listed(seller, category);
        String filter = "?categoryId=" + category + "&size=";
        long start = selects();
        JsonNode first = list(filter + "2");
        long full = selects();
        JsonNode last = list(filter + "2&page=1");
        long partial = selects();
        assertThat(partial-full).isEqualTo(full-start-1);
        assertThat(contentIds(first)).hasSize(2);
        assertThat(contentIds(last)).hasSize(1).doesNotContainAnyElementsOf(contentIds(first));
        for (JsonNode page : List.of(first,last,list(filter+"4"),list(filter+"2&page=9"))) {
            assertThat(page.at("/data/totalElements").asLong()).isEqualTo(3);
        }
    }

    private long selects() {
        return jdbcTemplate.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (rs, n) -> rs.getLong(2));
    }

    private List<JsonNode> bothViews(long item, long seller) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products/{id}", item))
                .andExpect(status().isOk()).andReturn();
        return List.of(objectMapper.readTree(result.getResponse().getContentAsByteArray()).required("data"),
                list("?sellerId=" + seller).at("/data/content/0"));
    }

    private void sale(long seller, long buyer, long category, Integer stars) {
        long product = fixture.createProduct(seller, category, unique("sold"), AuditStatus.APPROVED, ListingStatus.SOLD);
        long reservation = fixture.createReservation(product, buyer, seller, ReservationStatus.COMPLETED);
        if (stars != null) {
            jdbcTemplate.update("""
                    INSERT INTO reviews(id,reservation_id,reviewer_id,reviewee_id,rating,created_at)
                    VALUES (?,?,?,?,?,UTC_TIMESTAMP(3))
                    """, idGenerator.nextId(), reservation, buyer, seller, stars);
        }
    }

    private long listed(long seller, long category) {
        return fixture.createProduct(seller, category, unique("item"), AuditStatus.APPROVED, ListingStatus.LISTED);
    }

    private FixtureData fixtureWithFreeAndReserved() {
        long seller = fixture.createUser(UserStatus.ACTIVE);
        long buyer = fixture.createUser(UserStatus.ACTIVE);
        long category = fixture.createCategory(null, unique("FREE_RESERVED_CAT"), 1, true);
        long freeProduct = fixture.createProduct(seller, category, unique("free"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        long reservedProduct = fixture.createProduct(seller, category, unique("reserved"),
                AuditStatus.APPROVED, ListingStatus.LISTED);
        fixture.createReservation(reservedProduct, buyer, seller, ReservationStatus.PENDING);
        return new FixtureData(category, freeProduct, reservedProduct,
                jdbcTemplate.queryForObject("SELECT title FROM products WHERE id = ?",
                        String.class, freeProduct));
    }

    private JsonNode list(String query) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products" + query))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static List<Long> contentIds(JsonNode body) {
        List<Long> ids = new ArrayList<>();
        body.path("data").path("content").forEach(node -> ids.add(node.path("id").asLong()));
        return ids;
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private record FixtureData(long categoryId, long freeProductId, long reservedProductId,
                               String freeTitle) {
    }
}
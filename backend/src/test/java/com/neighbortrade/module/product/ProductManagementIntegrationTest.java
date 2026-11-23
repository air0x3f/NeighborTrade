package com.neighbortrade.module.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.RoleRepository;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.security.jwt.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductManagementIntegrationTest {

    private static final String PASSWORD = "Password123!";
    private static final long ACTIVE_CATEGORY = 1101L;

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

    @BeforeEach
    void setUp() {
        fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
    }

    @Test
    void unauthenticatedCreateReturns401() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody(ACTIVE_CATEGORY, "No auth"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void userCreatesProductWithServerOwnedSellerAndInitialState() throws Exception {
        UserContext owner = user("owner");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Created product"));

        long productId = created.path("data").path("id").asLong();
        assertThat(productId).isPositive();
        assertThat(created.path("data").path("seller").path("id").asLong()).isEqualTo(owner.id());
        assertThat(created.path("data").path("auditStatus").asText()).isEqualTo("PENDING");
        assertThat(created.path("data").path("listingStatus").asText()).isEqualTo("DRAFT");
        assertThat(created.path("data").path("availability").asText()).isEqualTo("FREE");

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT seller_id, audit_status, listing_status
                FROM products WHERE id = ?
                """, productId);
        assertThat(((Number) row.get("seller_id")).longValue()).isEqualTo(owner.id());
        assertThat(row.get("audit_status")).isEqualTo("PENDING");
        assertThat(row.get("listing_status")).isEqualTo("DRAFT");
        assertThat(auditCount(productId, "PRODUCT_CREATED")).isEqualTo(1);
    }

    @Test
    void forgedSellerStatusAndIdAreIgnoredOnCreate() throws Exception {
        UserContext owner = user("owner");
        UserContext other = user("other");
        Map<String, Object> forged = new HashMap<>();
        forged.put("id", 1);
        forged.put("sellerId", other.id());
        forged.put("auditStatus", "APPROVED");
        forged.put("listingStatus", "LISTED");
        forged.put("categoryId", ACTIVE_CATEGORY);
        forged.put("title", "Forged fields");
        forged.put("description", "description");
        forged.put("price", 10.00);
        forged.put("conditionCode", "GOOD");
        forged.put("provinceCode", "310000");
        forged.put("cityCode", "310100");
        forged.put("districtCode", "310101");
        forged.put("locationText", "Shanghai");
        String body = objectMapper.writeValueAsString(forged);

        JsonNode created = performCreate(owner.token(), body, 201);
        long productId = created.path("data").path("id").asLong();
        assertThat(created.path("data").path("seller").path("id").asLong()).isEqualTo(owner.id());
        assertThat(created.path("data").path("auditStatus").asText()).isEqualTo("PENDING");
        assertThat(created.path("data").path("listingStatus").asText()).isEqualTo("DRAFT");
        assertThat(productId).isNotEqualTo(1L);
    }

    @Test
    void invalidCategoryConditionPriceAndRegionAreRejected() throws Exception {
        UserContext owner = user("owner");

        Map<String, Object> missingCategory = createBody(999999999L, "Missing category");
        performCreate(owner.token(), objectMapper.writeValueAsString(missingCategory), 400);

        long inactiveCategory = fixture.createCategory(null, unique("INACTIVE_CAT"), 1, false);
        performCreate(owner.token(), objectMapper.writeValueAsString(
                createBody(inactiveCategory, "Inactive category")), 400);

        Map<String, Object> invalidCondition = createBody(ACTIVE_CATEGORY, "Invalid condition");
        invalidCondition.put("conditionCode", "MINT");
        performCreate(owner.token(), objectMapper.writeValueAsString(invalidCondition), 400);

        Map<String, Object> negativePrice = createBody(ACTIVE_CATEGORY, "Negative price");
        negativePrice.put("price", -1);
        performCreate(owner.token(), objectMapper.writeValueAsString(negativePrice), 400);

        Map<String, Object> tooLargePrice = createBody(ACTIVE_CATEGORY, "Too large");
        tooLargePrice.put("price", new BigDecimal("100000000.00"));
        performCreate(owner.token(), objectMapper.writeValueAsString(tooLargePrice), 400);

        Map<String, Object> invalidRegion = createBody(ACTIVE_CATEGORY, "Invalid region");
        invalidRegion.put("provinceCode", "abc");
        performCreate(owner.token(), objectMapper.writeValueAsString(invalidRegion), 400);
    }

    @Test
    void ownerCanReadAndEditOwnPendingProduct() throws Exception {
        UserContext owner = user("owner");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Owner edit"));
        long productId = created.path("data").path("id").asLong();
        JsonNode detail = ownerDetail(owner.token(), productId);
        assertThat(detail.path("data").path("auditStatus").asText()).isEqualTo("PENDING");

        Map<String, Object> update = updateBody(created, "Owner edited", ACTIVE_CATEGORY);
        JsonNode updated = performUpdate(owner.token(), productId, update, 200);

        assertThat(updated.path("data").path("title").asText()).isEqualTo("Owner edited");
        assertThat(updated.path("data").path("auditStatus").asText()).isEqualTo("PENDING");
        assertThat(updated.path("data").path("listingStatus").asText()).isEqualTo("DRAFT");
        assertThat(updated.path("data").path("updatedAt").asText())
                .isNotEqualTo(created.path("data").path("updatedAt").asText());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT title FROM products WHERE id = ?", String.class, productId))
                .isEqualTo("Owner edited");
        assertThat(auditCount(productId, "PRODUCT_UPDATED")).isEqualTo(1);
    }

    @Test
    void nonOwnerCannotReadOrEditAndUnknownProductIs404() throws Exception {
        UserContext owner = user("owner");
        UserContext other = user("other");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Owned"));
        long productId = created.path("data").path("id").asLong();

        mockMvc.perform(get("/api/my/products/{id}", productId)
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        performUpdate(other.token(), productId,
                updateBody(created, "Hacked", ACTIVE_CATEGORY), 403);

        mockMvc.perform(get("/api/my/products/{id}", 999999999L)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isNotFound());
        performUpdate(owner.token(), 999999999L,
                updateBody(created, "Missing", ACTIVE_CATEGORY), 404);
    }

    @Test
    void protectedFieldsCannotBeChangedByUpdateBody() throws Exception {
        UserContext owner = user("owner");
        UserContext other = user("other");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Protected"));
        long productId = created.path("data").path("id").asLong();

        Map<String, Object> update = updateBody(created, "Still owned", ACTIVE_CATEGORY);
        update.put("id", 1);
        update.put("sellerId", other.id());
        update.put("auditStatus", "APPROVED");
        update.put("listingStatus", "LISTED");
        JsonNode updated = performUpdate(owner.token(), productId, update, 200);

        assertThat(updated.path("data").path("id").asLong()).isEqualTo(productId);
        assertThat(updated.path("data").path("seller").path("id").asLong()).isEqualTo(owner.id());
        assertThat(updated.path("data").path("auditStatus").asText()).isEqualTo("PENDING");
        assertThat(updated.path("data").path("listingStatus").asText()).isEqualTo("DRAFT");
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT seller_id, audit_status, listing_status FROM products WHERE id = ?", productId);
        assertThat(((Number) row.get("seller_id")).longValue()).isEqualTo(owner.id());
        assertThat(row.get("audit_status")).isEqualTo("PENDING");
        assertThat(row.get("listing_status")).isEqualTo("DRAFT");
    }

    @Test
    void approvedUnlistedProductIsResetToPendingAfterEdit() throws Exception {
        UserContext owner = user("owner");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Approved"));
        long productId = created.path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE products SET audit_status = 'APPROVED' WHERE id = ?", productId);
        String updatedAt = ownerDetail(owner.token(), productId)
                .path("data").path("updatedAt").asText();

        Map<String, Object> update = updateBody(created, "Approved edited", ACTIVE_CATEGORY);
        update.put("expectedUpdatedAt", updatedAt);
        JsonNode updated = performUpdate(owner.token(), productId, update, 200);

        assertThat(updated.path("data").path("auditStatus").asText()).isEqualTo("PENDING");
        assertThat(updated.path("data").path("listingStatus").asText()).isEqualTo("DRAFT");
    }

    @Test
    void rejectedProductStaysRejectedAfterEditAndListedOrSoldCannotBeEdited() throws Exception {
        UserContext owner = user("owner");
        JsonNode rejectedCreated = create(owner.token(), createBody(ACTIVE_CATEGORY, "Rejected"));
        long rejectedId = rejectedCreated.path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE products SET audit_status = 'REJECTED' WHERE id = ?", rejectedId);
        String rejectedUpdatedAt = ownerDetail(owner.token(), rejectedId)
                .path("data").path("updatedAt").asText();
        Map<String, Object> rejectedUpdate = updateBody(rejectedCreated, "Rejected edited", ACTIVE_CATEGORY);
        rejectedUpdate.put("expectedUpdatedAt", rejectedUpdatedAt);
        JsonNode rejected = performUpdate(owner.token(), rejectedId, rejectedUpdate, 200);
        assertThat(rejected.path("data").path("auditStatus").asText()).isEqualTo("REJECTED");

        long listedId = create(owner.token(), createBody(ACTIVE_CATEGORY, "Listed"))
                .path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE products SET audit_status='APPROVED', listing_status='LISTED' WHERE id=?", listedId);
        String listedUpdatedAt = ownerDetail(owner.token(), listedId)
                .path("data").path("updatedAt").asText();
        Map<String, Object> listedUpdate = updateBody(
                objectMapper.readTree("{\"data\":{\"updatedAt\":\"" + listedUpdatedAt + "\"}}"),
                "Listed edited", ACTIVE_CATEGORY);
        performUpdate(owner.token(), listedId, listedUpdate, 409);

        long soldId = create(owner.token(), createBody(ACTIVE_CATEGORY, "Sold"))
                .path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE products SET audit_status='APPROVED', listing_status='SOLD' WHERE id=?", soldId);
        Map<String, Object> soldUpdate = updateBody(
                objectMapper.readTree("{\"data\":{\"updatedAt\":\"" + listedUpdatedAt + "\"}}"),
                "Sold edited", ACTIVE_CATEGORY);
        performUpdate(owner.token(), soldId, soldUpdate, 409);
    }

    @Test
    void activeReservationBlocksEditEvenBeforeStateValidation() throws Exception {
        UserContext owner = user("owner");
        UserContext buyer = user("buyer");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Reserved"));
        long productId = created.path("data").path("id").asLong();
        fixture.createReservation(productId, buyer.id(), owner.id(),
                com.neighbortrade.common.contract.ReservationStatus.PENDING);

        Map<String, Object> update = updateBody(created, "Must not edit", ACTIVE_CATEGORY);
        performUpdate(owner.token(), productId, update, 409);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT title FROM products WHERE id = ?", String.class, productId))
                .isEqualTo("Reserved");
    }

    @Test
    void staleExpectedUpdatedAtReturns409AndDoesNotPartiallyUpdate() throws Exception {
        UserContext owner = user("owner");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Version one"));
        long productId = created.path("data").path("id").asLong();
        String oldVersion = created.path("data").path("updatedAt").asText();

        Map<String, Object> first = updateBody(created, "Version two", ACTIVE_CATEGORY);
        performUpdate(owner.token(), productId, first, 200);

        Map<String, Object> stale = updateBody(created, "Must not overwrite", ACTIVE_CATEGORY);
        stale.put("expectedUpdatedAt", oldVersion);
        performUpdate(owner.token(), productId, stale, 409);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT title FROM products WHERE id = ?", String.class, productId))
                .isEqualTo("Version two");
        assertThat(auditCount(productId, "PRODUCT_UPDATED")).isEqualTo(1);
    }

    @Test
    void missingExpectedUpdatedAtIsValidationError() throws Exception {
        UserContext owner = user("owner");
        JsonNode created = create(owner.token(), createBody(ACTIVE_CATEGORY, "Need version"));
        long productId = created.path("data").path("id").asLong();
        Map<String, Object> update = updateBody(created, "No version", ACTIVE_CATEGORY);
        update.remove("expectedUpdatedAt");
        performUpdate(owner.token(), productId, update, 400);
    }

    private JsonNode create(String token, Map<String, Object> body) throws Exception {
        return performCreate(token, objectMapper.writeValueAsString(body), 201);
    }

    private JsonNode performCreate(String token, String body, int expectedStatus) throws Exception {
        var request = post("/api/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        MvcResult result = mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode performUpdate(String token, long productId, Map<String, Object> body, int expectedStatus)
            throws Exception {
        MvcResult result = mockMvc.perform(put("/api/products/{id}", productId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode ownerDetail(String token, long productId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/my/products/{id}", productId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private Map<String, Object> createBody(long categoryId, String title) {
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", categoryId);
        body.put("title", title);
        body.put("description", "A valid product description");
        body.put("price", new BigDecimal("12.34"));
        body.put("conditionCode", "GOOD");
        body.put("defects", "small scratch");
        body.put("usageDescription", "used lightly");
        body.put("repairHistory", null);
        body.put("provinceCode", "310000");
        body.put("cityCode", "310100");
        body.put("districtCode", "310101");
        body.put("locationText", "Shanghai");
        return body;
    }

    private Map<String, Object> updateBody(JsonNode created, String title, long categoryId) {
        Map<String, Object> body = createBody(categoryId, title);
        body.put("expectedUpdatedAt", created.path("data").path("updatedAt").asText());
        return body;
    }

    private int auditCount(long productId, String actionType) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM audit_logs
                WHERE business_type = 'PRODUCT' AND business_id = ? AND action_type = ?
                """, Integer.class, productId, actionType);
        return count == null ? 0 : count;
    }

    private UserContext user(String prefix) {
        UserEntity user = new UserEntity();
        user.setId(idGenerator.nextId());
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        user.setUsername(prefix + "_" + suffix);
        user.setEmail(prefix + "_" + suffix + "@example.com");
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setDisplayName("Test " + prefix);
        user.setStatus(UserStatus.ACTIVE);
        user.addRole(roleRepository.findByRoleCode("USER").orElseThrow());
        userRepository.saveAndFlush(user);
        return new UserContext(user.getId(), jwtService.createAccessToken(user.getId(), Set.of("USER")));
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private record UserContext(long id, String token) {
    }

    @Test void structuredIntentIsStoredAndReturnedForEveryKind() throws Exception {
        var owner=user("intent");
        for(String kind: java.util.List.of("SALE","GIFT","EXCHANGE")) {
            var body=createBody(ACTIVE_CATEGORY,"Intent "+kind);body.put("intentType",kind);body.put("price",kind.equals("GIFT")?BigDecimal.ZERO:new BigDecimal("12.34"));
            body.put("exchangeTerms",kind.equals("EXCHANGE")?"Exchange for a reading lamp":null);
            var created=create(owner.token(),body);long id=created.path("data").path("id").asLong();
            assertThat(created.path("data").path("intentType").asText()).isEqualTo(kind);
            assertThat(ownerDetail(owner.token(),id).path("data").path("intentType").asText()).isEqualTo(kind);
            assertThat(jdbcTemplate.queryForObject("SELECT intent_type FROM products WHERE id=?",String.class,id)).isEqualTo(kind);
        }
    }
    @Test void malformedIntentNeverCreatesAProduct() throws Exception {
        var owner=user("invalidintent");long before=jdbcTemplate.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=?",Long.class,owner.id());
        for(String kind:java.util.List.of("GIFT","EXCHANGE","UNKNOWN")) {
            var body=createBody(ACTIVE_CATEGORY,"Invalid "+kind);body.put("intentType",kind);body.put("exchangeTerms"," ");
            performCreate(owner.token(),objectMapper.writeValueAsString(body),400);
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=?",Long.class,owner.id())).isEqualTo(before);
    }
    @Test void structuredIntentCanBeEditedAndRequiresTheOwner() throws Exception {
        var owner=user("intentowner");var stranger=user("intentstranger");var created=create(owner.token(),createBody(ACTIVE_CATEGORY,"Editable intent"));long id=created.path("data").path("id").asLong();
        var update=updateBody(created,"Gift after editing",ACTIVE_CATEGORY);update.put("intentType","GIFT");update.put("price",BigDecimal.ZERO);
        performUpdate(stranger.token(),id,update,403);var gift=performUpdate(owner.token(),id,update,200);
        assertThat(jdbcTemplate.queryForObject("SELECT intent_type FROM products WHERE id=?",String.class,id)).isEqualTo("GIFT");
        var sale=updateBody(gift,"Back to sale",ACTIVE_CATEGORY);sale.put("intentType","SALE");performUpdate(owner.token(),id,sale,200);
        assertThat(jdbcTemplate.queryForObject("SELECT price FROM products WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("12.34");
    }
    @Test void publicIntentFilterUsesRealColumnsAndRejectsUnknownKinds() throws Exception {
        var owner=user("filterintent");String marker="intentfilter"+idGenerator.nextId();
        for(String kind:java.util.List.of("SALE","GIFT","EXCHANGE")) {
            var body=createBody(ACTIVE_CATEGORY,marker+kind);body.put("intentType",kind);body.put("price",kind.equals("GIFT")?BigDecimal.ZERO:new BigDecimal("12.34"));body.put("exchangeTerms",kind.equals("EXCHANGE")?"Lamp":null);
            long id=create(owner.token(),body).path("data").path("id").asLong();jdbcTemplate.update("UPDATE products SET audit_status='APPROVED',listing_status='LISTED',published_at=UTC_TIMESTAMP(3) WHERE id=?",id);
        }
        for(String kind:java.util.List.of("SALE","GIFT","EXCHANGE"))mockMvc.perform(get("/api/products").param("keyword",marker).param("intentType",kind))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1)).andExpect(jsonPath("$.data.content[0].intentType").value(kind));
        mockMvc.perform(get("/api/products").param("intentType","UNKNOWN")).andExpect(status().isBadRequest());
    }
    @Test void soldItemCopyCreatesANewDraftWithoutChangingOriginalHistory() throws Exception {
        var owner=user("republish");var created=create(owner.token(),createBody(ACTIVE_CATEGORY,"Original item"));long original=created.path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE products SET audit_status='APPROVED',listing_status='SOLD' WHERE id=?",original);
        var copy=create(owner.token(),createBody(ACTIVE_CATEGORY,"Reposted item"));long next=copy.path("data").path("id").asLong();
        assertThat(next).isNotEqualTo(original);assertThat(jdbcTemplate.queryForObject("SELECT listing_status FROM products WHERE id=?",String.class,original)).isEqualTo("SOLD");
        assertThat(copy.path("data").path("listingStatus").asText()).isEqualTo("DRAFT");assertThat(copy.path("data").path("auditStatus").asText()).isEqualTo("PENDING");
    }
    @Test void databaseRejectsInvalidGiftOrConditionlessExchange() throws Exception {
        var owner=user("intentcheck");long id=create(owner.token(),createBody(ACTIVE_CATEGORY,"Check intent")).path("data").path("id").asLong();
        org.assertj.core.api.Assertions.assertThatThrownBy(()->jdbcTemplate.update("UPDATE products SET intent_type='GIFT' WHERE id=?",id)).isInstanceOf(org.springframework.jdbc.UncategorizedSQLException.class).satisfies(error->assertThat(((org.springframework.jdbc.UncategorizedSQLException)error).getSQLException().getErrorCode()).isEqualTo(3819));
        org.assertj.core.api.Assertions.assertThatThrownBy(()->jdbcTemplate.update("UPDATE products SET intent_type='EXCHANGE',exchange_terms=' ' WHERE id=?",id)).isInstanceOf(org.springframework.jdbc.UncategorizedSQLException.class).satisfies(error->assertThat(((org.springframework.jdbc.UncategorizedSQLException)error).getSQLException().getErrorCode()).isEqualTo(3819));
    }
}

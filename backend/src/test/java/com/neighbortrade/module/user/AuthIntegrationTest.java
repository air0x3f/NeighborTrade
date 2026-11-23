package com.neighbortrade.module.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.RoleRepository;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.security.jwt.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthIntegrationTest {

    private static final String PASSWORD = "Password123!";
    private static final String ASCII_8 = "Abc123!?";
    private static final String ASCII_64 = "A".repeat(64);
    private static final String MULTIBYTE_72 = "密".repeat(24);
    private static final String MULTIBYTE_73 = "密".repeat(24) + "A";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void registrationCreatesActiveUserWithUserRoleOnly() throws Exception {
        String username = uniqueUsername();
        String email = username + "@example.com";

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "password", PASSWORD,
                                "displayName", "Registration Test",
                                "role", "ADMIN",
                                "status", "BANNED"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.roles[0]").value("USER"))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        long id = body.path("data").path("id").asLong();
        UserEntity user = userRepository.findWithRolesById(id).orElseThrow();
        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(user.getRoles()).extracting(role -> role.getRoleCode()).containsExactly("USER");
        assertThat(user.getPasswordHash()).startsWith("$2");
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, user.getPasswordHash())).isTrue();
    }

    @Test
    void eightAsciiCharacterPasswordRegistersAndLogsIn() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com", ASCII_8);
        login(username, ASCII_8);
    }

    @Test
    void sixtyFourAsciiCharacterPasswordRegisters() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com", ASCII_64);
    }

    @Test
    void passwordShorterThanEightCharactersIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", uniqueUsername(),
                                "email", uniqueUsername() + "@example.com",
                                "password", "Abc123!",
                                "displayName", "Short Password"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void passwordLongerThanSixtyFourCharactersIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", uniqueUsername(),
                                "email", uniqueUsername() + "@example.com",
                                "password", "A".repeat(65),
                                "displayName", "Long Password"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void multibytePasswordAtSeventyTwoBytesRegistersAndLogsIn() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com", MULTIBYTE_72);
        login(username, MULTIBYTE_72);
    }

    @Test
    void multibytePasswordOverSeventyTwoBytesIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", uniqueUsername(),
                                "email", uniqueUsername() + "@example.com",
                                "password", MULTIBYTE_73,
                                "displayName", "Too Many Bytes"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void overlongLoginPasswordIsRejectedWithoutTruncationOrLeak() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com", MULTIBYTE_72);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", username,
                                "password", MULTIBYTE_73
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertThat(response).doesNotContain(MULTIBYTE_73);
        assertThat(response).doesNotContain("BCryptPasswordEncoder");
        assertThat(response).doesNotContain("java.lang");
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void duplicateUsernameIsRejected() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", "other-" + username + "@example.com",
                                "password", PASSWORD,
                                "displayName", "Duplicate"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_ALREADY_EXISTS"));
    }

    @Test
    void correctPasswordLoginReturnsJwtAndMeWorks() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");

        String token = login(username, PASSWORD);

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.roles[0]").value("USER"))
                .andExpect(jsonPath("$.data.email").doesNotExist())
                .andExpect(jsonPath("$.data.phone").doesNotExist());
    }

    @Test
    void loginWithEmailWorks() throws Exception {
        String username = uniqueUsername();
        String email = username + "@example.com";
        register(username, email);

        String token = login(email, PASSWORD);

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(username));
    }

    @Test
    void wrongPasswordAndUnknownAccountShareTheSameResponse() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");

        MvcResult wrongPassword = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", username,
                                "password", "DefinitelyWrong123!"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();

        MvcResult unknown = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", "missing-" + username,
                                "password", PASSWORD
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();

        assertThat(objectMapper.readTree(wrongPassword.getResponse().getContentAsString())
                .path("message").asText())
                .isEqualTo(objectMapper.readTree(unknown.getResponse().getContentAsString())
                        .path("message").asText());
    }

    @Test
    void suspendedAccountCanLoginToLimitedPages() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");
        UserEntity user = userRepository.findByUsernameIgnoreCase(username).orElseThrow();
        jdbcTemplate.update("UPDATE users SET status = ? WHERE id = ?", "SUSPENDED", user.getId());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", username,
                                "password", PASSWORD
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void activeAccountRestrictionAllowsLimitedLogin() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");
        UserEntity user = userRepository.findByUsernameIgnoreCase(username).orElseThrow();
        UserEntity admin = createAdmin(uniqueUsername());

        jdbcTemplate.update("""
                INSERT INTO punishments
                    (id, user_id, punishment_type, reason, scope_code, scope_detail,
                     is_permanent, status, start_at, end_at, source_decision_id, created_by)
                VALUES (?, ?, 'PERMANENT_BAN', 'test restriction', 'ACCOUNT', NULL,
                        1, 'ACTIVE', UTC_TIMESTAMP(3), NULL, NULL, ?)
                """, idGenerator.nextId(), user.getId(), admin.getId());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", username,
                                "password", PASSWORD
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void protectedEndpointWithoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void expiredTokenReturns401() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");
        UserEntity user = userRepository.findByUsernameIgnoreCase(username).orElseThrow();
        Instant now = Instant.now();
        String expired = jwtService.createToken(
                user.getId(), Set.of("USER"), now.minus(2, ChronoUnit.HOURS), now.minus(1, ChronoUnit.HOURS));

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void invalidSignatureTokenReturns401() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");
        UserEntity user = userRepository.findByUsernameIgnoreCase(username).orElseThrow();
        String wrongKeyToken = Jwts.builder()
                .subject(user.getId().toString())
                .issuer("neighbortrade")
                .issuedAt(new java.util.Date())
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(
                        "different-test-secret-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + wrongKeyToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void userCannotAccessAdminEndpoint() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");
        String token = login(username, PASSWORD);

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void adminCanAccessAdminEndpoint() throws Exception {
        String username = uniqueUsername();
        createAdmin(username);
        String token = login(username, PASSWORD);

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void statusChangePreservesExistingTokenForLimitedPages() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com");
        String token = login(username, PASSWORD);
        UserEntity user = userRepository.findByUsernameIgnoreCase(username).orElseThrow();

        jdbcTemplate.update("UPDATE users SET status = ? WHERE id = ?", "BANNED", user.getId());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));
    }

    @Test
    void restrictedExistingSessionKeepsNoticesAndHistoryButCannotTradeOrPublish() throws Exception {
        String username=uniqueUsername(); register(username,username+"@example.com");
        String token=login(username,PASSWORD);
        long id=userRepository.findByUsernameIgnoreCase(username).orElseThrow().getId();
        jdbcTemplate.update("UPDATE users SET status='SUSPENDED' WHERE id=?",id);
        mockMvc.perform(get("/api/auth/access").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.limitedAccount").value(true))
                .andExpect(jsonPath("$.data.canTrade").value(false));
        for (String path : new String[]{"/api/my/notifications", "/api/my/reservations"}) {
            mockMvc.perform(get(path).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/reservations").header("Authorization","Bearer "+token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":1}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_RESTRICTED"));
        mockMvc.perform(post("/api/my/products/1/submit-audit").header("Authorization","Bearer "+token))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_RESTRICTED"));
    }

    @Test
    void featureScopesAndFutureAndExpiredRestrictionsAreEvaluatedIndependently() throws Exception {
        String username=uniqueUsername();register(username,username+"@example.com");
        long id=userRepository.findByUsernameIgnoreCase(username).orElseThrow().getId();
        long admin=createAdmin(uniqueUsername()).getId();String token=login(username,PASSWORD);
        long penalty=idGenerator.nextId();
        jdbcTemplate.update("""
            INSERT INTO punishments(id,user_id,punishment_type,reason,scope_code,is_permanent,status,start_at,end_at,created_by)
            VALUES (?,?,'FEATURE_RESTRICTION','test','LISTING',0,'ACTIVE',DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 1 DAY),?)
            """,penalty,id,admin);
        assertAccess(token,false,true);
        jdbcTemplate.update("UPDATE punishments SET scope_code='TRADING' WHERE id=?",penalty);
        assertAccess(token,true,false);
        mockMvc.perform(post("/api/reservations").header("Authorization","Bearer "+token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":1}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_RESTRICTED"));
        jdbcTemplate.update("UPDATE punishments SET start_at=DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 1 HOUR) WHERE id=?",penalty);
        assertAccess(token,true,true);
        jdbcTemplate.update("UPDATE punishments SET start_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 2 DAY),end_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 DAY) WHERE id=?",penalty);
        assertAccess(token,true,true);
    }

    @Test
    void permanentlyRestrictedAdminCannotRetainManagementAuthority() throws Exception {
        String username=uniqueUsername();UserEntity admin=createAdmin(username);String token=login(username,PASSWORD);
        jdbcTemplate.update("UPDATE users SET status='BANNED' WHERE id=?",admin.getId());
        mockMvc.perform(get("/api/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/ping").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        assertAccess(token,false,false);
    }

    @Test
    void deactivatedAccountStillCannotAuthenticate() throws Exception {
        String username=uniqueUsername();register(username,username+"@example.com");String token=login(username,PASSWORD);
        long id=userRepository.findByUsernameIgnoreCase(username).orElseThrow().getId();
        jdbcTemplate.update("UPDATE users SET status='DEACTIVATED' WHERE id=?",id);
        mockMvc.perform(get("/api/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("identifier",username,"password",PASSWORD))))
                .andExpect(status().isUnauthorized());
    }

    private void assertAccess(String token,boolean publish,boolean trade) throws Exception {
        mockMvc.perform(get("/api/auth/access").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.canPublish").value(publish))
                .andExpect(jsonPath("$.data.canTrade").value(trade));
    }

    private void register(String username, String email) throws Exception {
        register(username, email, PASSWORD);
    }

    private void register(String username, String email, String password) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "password", password,
                                "displayName", "Test User"
                        ))))
                .andExpect(status().isCreated());
    }

    private String login(String identifier, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", identifier,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }

    private UserEntity createAdmin(String username) {
        UserEntity admin = new UserEntity();
        admin.setId(idGenerator.nextId());
        admin.setUsername(username);
        admin.setEmail(username + "@example.com");
        admin.setPasswordHash(passwordEncoder.encode(PASSWORD));
        admin.setDisplayName("Admin Test");
        admin.setStatus(UserStatus.ACTIVE);
        admin.addRole(roleRepository.findByRoleCode("ADMIN").orElseThrow());
        return userRepository.saveAndFlush(admin);
    }

    private static String uniqueUsername() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}

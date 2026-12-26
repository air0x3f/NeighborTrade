package com.neighbortrade.module.user.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.user.dto.LoginRequest;
import com.neighbortrade.module.user.dto.LoginResponse;
import com.neighbortrade.module.user.dto.RegisterRequest;
import com.neighbortrade.module.user.dto.UserSummary;
import com.neighbortrade.module.user.entity.RoleEntity;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.RoleRepository;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.module.user.validation.PasswordPolicy;
import com.neighbortrade.security.jwt.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private static final String USER_ROLE = "USER";
    private static final String PHONE_PATTERN = "^\\+?[0-9]{6,20}$";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final SnowflakeIdGenerator idGenerator;
    private final JwtService jwtService;
    private final AccountAccessService accountAccessService;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate db;
    private final String dummyPasswordHash;

    public AuthService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       PasswordEncoder passwordEncoder,
                       SnowflakeIdGenerator idGenerator,
                       JwtService jwtService,
                       AccountAccessService accountAccessService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.idGenerator = idGenerator;
        this.jwtService = jwtService;
        this.accountAccessService = accountAccessService;
        this.dummyPasswordHash = passwordEncoder.encode("not-a-real-user-password");
    }

    @Transactional
    public UserSummary register(RegisterRequest request) {
        PasswordPolicy.requireValid(request.password());
        String username = request.username().trim();
        String email = normalize(request.email());
        String phone = normalize(request.phone());
        if (email == null && phone == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "email or phone is required");
        }

        if (userRepository.existsByUsernameIgnoreCase(username)
                || (email != null && userRepository.existsByEmailIgnoreCase(email))
                || (phone != null && userRepository.existsByPhone(phone))) {
            throw new ApiException(ErrorCode.ACCOUNT_ALREADY_EXISTS);
        }

        RoleEntity userRole = roleRepository.findByRoleCode(USER_ROLE)
                .orElseThrow(() -> new IllegalStateException("USER role is missing from the database"));

        UserEntity user = new UserEntity();
        user.setId(idGenerator.nextId());
        user.setUsername(username);
        user.setEmail(email);
        user.setPhone(phone);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        com.neighbortrade.common.contract.PublicText.safe(request.displayName());
        user.setDisplayName(request.displayName().trim());
        // Registration can only create an ACTIVE USER. Status and roles are never
        // accepted from the client.
        user.setStatus(UserStatus.ACTIVE);
        user.addRole(userRole);

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            // May happen when two registrations race past the exists() checks.
            log.warn("Registration violated a unique constraint");
            throw new ApiException(ErrorCode.ACCOUNT_ALREADY_EXISTS);
        }
        return toSummary(user);
    }

    @Transactional
    public LoginResponse login(LoginRequest request) {
        PasswordPolicy.requireValid(request.password());
        String identifier = request.identifier().trim();
        Optional<UserEntity> user = findByIdentifier(identifier);

        // Always perform a BCrypt comparison, even for an unknown identifier, to
        // reduce account-existence timing leakage.
        String hash = user.map(UserEntity::getPasswordHash).orElse(dummyPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);

        if (user.isEmpty() || !passwordMatches || !accountAccessService.isLoginAllowed(user.get())) {
            // Same response for unknown user, wrong password and restricted account.
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }

        UserEntity authenticated = user.get();
        // Serialize token creation with credential replacement. Never write back a stale password.
        if (!hash.equals(db.queryForObject("SELECT password_hash FROM users WHERE id=? AND status<>'DEACTIVATED' FOR UPDATE",
                String.class, authenticated.getId()))) throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        authenticated.setLastLoginAt(LocalDateTime.now(ZoneOffset.UTC));
        userRepository.save(authenticated);

        Set<String> roles = roleCodes(authenticated);
        String token = jwtService.createAccessToken(authenticated.getId(), roles);
        return new LoginResponse(token, "Bearer", jwtService.getAccessTokenSeconds(), toSummary(authenticated));
    }

    private Optional<UserEntity> findByIdentifier(String identifier) {
        if (identifier.contains("@")) {
            return userRepository.findByEmailIgnoreCase(identifier);
        }
        // Username first so an all-numeric username is not mistaken for a phone.
        Optional<UserEntity> byUsername = userRepository.findByUsernameIgnoreCase(identifier);
        if (byUsername.isPresent()) {
            return byUsername;
        }
        if (identifier.matches(PHONE_PATTERN)) {
            return userRepository.findByPhone(identifier);
        }
        return Optional.empty();
    }

    private UserSummary toSummary(UserEntity user) {
        var principal = accountAccessService.toPrincipal(user);
        return new UserSummary(user.getId(), user.getUsername(), user.getDisplayName(), principal.roles());
    }

    private Set<String> roleCodes(UserEntity user) {
        return user.getRoles().stream()
                .map(RoleEntity::getRoleCode)
                .sorted()
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

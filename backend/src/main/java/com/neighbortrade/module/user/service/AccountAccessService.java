package com.neighbortrade.module.user.service;

import com.neighbortrade.module.user.entity.RoleEntity;
import com.neighbortrade.module.user.entity.UserEntity;
import com.neighbortrade.module.user.entity.UserStatus;
import com.neighbortrade.module.user.repository.AccountRestrictionRepository;
import com.neighbortrade.module.user.repository.UserRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;

/**
 * Central account-status policy. It is invoked on every JWT request so a
 * status/restriction change takes effect without waiting for token expiry.
 */
@Service
public class AccountAccessService {

    private final UserRepository userRepository;
    private final AccountRestrictionRepository accountRestrictionRepository;

    public AccountAccessService(UserRepository userRepository,
                                AccountRestrictionRepository accountRestrictionRepository) {
        this.userRepository = userRepository;
        this.accountRestrictionRepository = accountRestrictionRepository;
    }

    @Transactional(readOnly = true)
    public boolean isLoginAllowed(UserEntity user) {
        // Restrictions remove capabilities, not access to notice/history/appeal rights.
        return user.getStatus() != UserStatus.DEACTIVATED;
    }

    @Transactional(readOnly = true)
    public Optional<AuthenticatedUser> loadActiveUser(Long userId) {
        Optional<UserEntity> user = userRepository.findWithRolesById(userId);
        if (user.isEmpty() || !isLoginAllowed(user.get())) {
            return Optional.empty();
        }
        return Optional.of(toPrincipal(user.get()));
    }

    public AuthenticatedUser toPrincipal(UserEntity user) {
        boolean limited = access(user).limitedAccount();
        Set<String> roles = limited ? Set.of("USER") : user.getRoles().stream()
                .map(RoleEntity::getRoleCode)
                .collect(Collectors.toUnmodifiableSet());
        return new AuthenticatedUser(user.getId(), user.getUsername(), user.getDisplayName(), roles);
    }

    @Transactional(readOnly = true)
    public AccessResponse access(Long userId) {
        return access(userRepository.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED)));
    }

    private AccessResponse access(UserEntity user) {
        Set<String> scopes = accountRestrictionRepository.activeScopes(user.getId());
        boolean limited = scopes.contains("CLOSING") || user.getStatus() != UserStatus.ACTIVE
                || scopes.stream().anyMatch(Set.of("ACCOUNT", "LOGIN", "ALL")::contains);
        return new AccessResponse(user.getStatus().name(), Set.copyOf(scopes), limited,
                !limited && !scopes.contains("LISTING"), !limited && !scopes.contains("TRADING"),
                !limited && !scopes.contains("COMMUNICATION"));
    }

    /** Called by method security on business writers, including direct service invocations. */
    @Transactional(readOnly = true)
    public boolean requireCapability(AuthenticatedUser actor, String capability) {
        if (actor == null) throw new ApiException(ErrorCode.UNAUTHORIZED);
        AccessResponse access = access(actor.id());
        boolean allowed = switch (capability) {
            case "LISTING" -> access.canPublish();
            case "TRADING" -> access.canTrade();
            // Existing obligations survive a closure request. All original restrictions still apply.
            case "FULFILLMENT" -> access.canTrade() ||
                    (access.restrictedScopes().contains("CLOSING") && "ACTIVE".equals(access.status())
                    && java.util.Collections.disjoint(access.restrictedScopes(),Set.of("ACCOUNT","LOGIN","ALL","TRADING")));
            case "COMMUNICATION" -> access.canCommunicate();
            default -> throw new IllegalArgumentException("Unknown account capability");
        };
        if (!allowed) throw new ApiException(ErrorCode.ACCOUNT_RESTRICTED);
        return true;
    }

    public record AccessResponse(String status, Set<String> restrictedScopes, boolean limitedAccount,
                                 boolean canPublish, boolean canTrade, boolean canCommunicate) { }
}

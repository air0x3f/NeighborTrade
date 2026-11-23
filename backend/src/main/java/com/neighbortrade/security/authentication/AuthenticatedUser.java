package com.neighbortrade.security.authentication;

import java.util.Set;

/**
 * Principal stored in the SecurityContext after a JWT is validated against
 * current database state.
 */
public record AuthenticatedUser(
        Long id,
        String username,
        String displayName,
        Set<String> roles
) {
}
package com.neighbortrade.module.user.validation;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Single source of truth for password length rules.
 *
 * <p>BCrypt's input limit is 72 <strong>bytes</strong>, not 72 characters.
 * A Java String's character count (code points) and its UTF-8 byte length are
 * different, so both constraints are enforced explicitly. Passwords are never
 * truncated.</p>
 */
public final class PasswordPolicy {

    public static final int MIN_CHARACTERS = 8;
    public static final int MAX_CHARACTERS = 64;
    public static final int MAX_UTF8_BYTES = 72;

    private PasswordPolicy() {
    }

    public static Optional<String> violation(String password) {
        if (password == null) {
            return Optional.of("password is required");
        }
        int characters = password.codePointCount(0, password.length());
        if (characters < MIN_CHARACTERS || characters > MAX_CHARACTERS) {
            return Optional.of("password must contain between 8 and 64 characters");
        }
        int utf8Bytes = password.getBytes(StandardCharsets.UTF_8).length;
        if (utf8Bytes > MAX_UTF8_BYTES) {
            return Optional.of("password must not exceed 72 UTF-8 bytes (BCrypt limit)");
        }
        return Optional.empty();
    }

    /**
     * Service-level defense in depth. Controllers already validate through
     * {@code @ValidPassword}; direct service callers get the same rule.
     */
    public static void requireValid(String password) {
        violation(password).ifPresent(message -> {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, message);
        });
    }
}
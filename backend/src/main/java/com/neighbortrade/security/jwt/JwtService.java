package com.neighbortrade.security.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final JwtProperties properties;
    private final SecretKey signingKey;

    private final org.springframework.jdbc.core.JdbcTemplate db;

    public JwtService(JwtProperties properties, org.springframework.jdbc.core.JdbcTemplate db) {
        this.db = db;
        this.properties = properties;
        this.signingKey = Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String createAccessToken(Long userId, Set<String> roles) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getAccessTokenMinutes(), ChronoUnit.MINUTES);
        return createToken(userId, roles, now, expiresAt);
    }

    /**
     * Internal/test hook for issuing a token with an explicit validity window.
     * Callers must not expose the token or its claims in logs.
     */
    public String createToken(Long userId, Set<String> roles, Instant issuedAt, Instant expiresAt) {
        String key = UUID.randomUUID().toString();
        String device = "客户端";
        if (org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
                instanceof org.springframework.web.context.request.ServletRequestAttributes current) {
            String agent = current.getRequest().getHeader("User-Agent");
            if (agent != null) device = List.of("Edg/", "Firefox/", "Chrome/", "Safari/").stream()
                    .filter(agent::contains).findFirst().orElse("浏览器/").replace("/", "");
        }
        db.update("INSERT INTO account_sessions(jti,user_id,device,expires_at) VALUES(?,?,?,?)",
                key,userId,device,java.sql.Timestamp.from(expiresAt));
        return Jwts.builder()
                .subject(userId.toString())
                .issuer(properties.getIssuer())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .id(key)
                .claim("roles", List.copyOf(roles))
                .signWith(signingKey)
                .compact();
    }

    /**
     * Returns the subject user id only. Role claims are informational; current
     * roles are loaded from the database by the authentication filter.
     */
    public Optional<Long> parseUserId(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(properties.getIssuer())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            long uid = Long.parseLong(claims.getSubject());
            if (!Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM account_sessions WHERE user_id=? AND jti=?
                    AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3))
                    """,Boolean.class,uid,claims.getId()))) return Optional.empty();
            return Optional.of(uid);
        } catch (org.springframework.dao.DataAccessException unavailable) {
            log.warn("Session store unavailable, refusing access");
            return Optional.empty();
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Rejected JWT: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public String sessionKey(String bearer) {
        return Jwts.parser().verifyWith(signingKey).requireIssuer(properties.getIssuer()).build()
                .parseSignedClaims(bearer.substring(7).trim()).getPayload().getId();
    }

    public long getAccessTokenSeconds() {
        return properties.getAccessTokenMinutes() * 60;
    }
}
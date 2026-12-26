package com.neighbortrade.security.authentication;

import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.security.jwt.JwtService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final org.springframework.jdbc.core.JdbcTemplate safetyDb;

    private final JwtService jwtService;
    private final AccountAccessService accountAccessService;

    public JwtAuthenticationFilter(JwtService jwtService, AccountAccessService accountAccessService, org.springframework.jdbc.core.JdbcTemplate safetyDb) {
        this.safetyDb=safetyDb;
        this.jwtService = jwtService;
        this.accountAccessService = accountAccessService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authorization.substring("Bearer ".length()).trim();
        Optional<Long> userId = jwtService.parseUserId(token);
        if (userId.isEmpty() || SecurityContextHolder.getContext().getAuthentication() != null) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            Optional<AuthenticatedUser> principal = accountAccessService.loadActiveUser(userId.get());
            if (principal.isEmpty()) {
                // Account deleted, disabled, or actively restricted. Do not trust
                // roles cached in the token; leave the request anonymous.
                filterChain.doFilter(request, response);
                return;
            }

            String path=request.getServletPath();
            if (path.isEmpty()) path=request.getRequestURI();
            if(path.startsWith("/api/assistant/") && "POST".equals(request.getMethod())
                    && safetyDb.queryForObject("SELECT COUNT(*) FROM account_privacy WHERE user_id=? AND preferences->>'$.ai'='false'",Integer.class,userId.get())>0){
                response.setStatus(403);
                return;
            }
            if(path.startsWith("/api/ops/exports") && safetyDb.queryForObject(
                    "SELECT COUNT(*) FROM account_sessions WHERE jti=? AND verified_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE AND revoked_at IS NULL",
                    Integer.class,jwtService.sessionKey(authorization))==0){
                response.setStatus(403);
                return;
            }
            List<SimpleGrantedAuthority> authorities = principal.get().roles().stream()
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .toList();
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal.get(), null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (RuntimeException ex) {
            // A database/outage failure must fail closed without leaking details.
            log.error("Could not resolve the authenticated account", ex);
            SecurityContextHolder.clearContext();
        }

        filterChain.doFilter(request, response);
    }
}
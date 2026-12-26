package com.neighbortrade.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.security.authentication.JwtAuthenticationFilter;
import com.neighbortrade.security.jwt.JwtService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.nio.charset.StandardCharsets;

/**
 * Stateless JWT security configuration. Public endpoints are limited to
 * registration, login and health/info. Every other request is authenticated.
 *
 * <p>CSRF is disabled because this phase exposes stateless JSON endpoints and
 * uses no cookie/session authentication. It must be revisited before any
 * browser session or cookie-based authentication is added.</p>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   ObjectMapper objectMapper,
                                                   JwtService jwtService, org.springframework.jdbc.core.JdbcTemplate safetyDb,
                                                   AccountAccessService accountAccessService,
                                                   @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {
        JwtAuthenticationFilter jwtAuthenticationFilter =
                new JwtAuthenticationFilter(jwtService, accountAccessService, safetyDb);

        if (apiDocsEnabled) {
            http.authorizeHttpRequests(auth -> auth.requestMatchers(
                    "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll());
        }

        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/api/auth/register",
                                "/api/auth/login", "/api/recovery/request", "/api/recovery/reset",
                                "/api/health",
                                "/api/chat/socket",
                                "/actuator/health",
                                "/actuator/info"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/ops/feed", "/api/spaces", "/api/spaces/nearby", "/api/spaces/spots", "/api/categories/tree", "/api/demands","/api/demands/*","/api/demands/*/photo",
                                "/api/people/**",
                                "/api/products",
                                "/api/products/*",
                                "/api/products/*/similar",
                                "/api/products/*/images/*",
                                "/api/users/*/review-summary"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/products/*/views").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, ex) ->
                                writeError(response, objectMapper, ErrorCode.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, ex) ->
                                writeError(response, objectMapper, ErrorCode.FORBIDDEN))
                );

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private static void writeError(HttpServletResponse response, ObjectMapper objectMapper, ErrorCode code)
            throws java.io.IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ApiResponse.failure(code));
    }
}

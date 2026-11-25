package com.ouc.academic;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.*;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class SecurityConfig {
    @Bean
    SecurityFilterChain security(HttpSecurity http, AuthService auth, Accounts accounts, ObjectMapper mapper,
                                 CsrfTokenRepository tokens,
                                 @org.springframework.beans.factory.annotation.Qualifier("corsSource") CorsConfigurationSource cors) throws Exception {
        http.cors(config -> config.configurationSource(cors))
                .csrf(config -> config.csrfTokenRepository(tokens).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .contentSecurityPolicy(policy -> policy.policyDirectives("default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'"))
                        .referrerPolicy(policy -> policy.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> ApiError.auth().write(response, mapper))
                        .accessDeniedHandler((request, response, error) -> {
                            if (error instanceof CsrfException) {
                                new ApiError(403, "CSRF_INVALID", "页面验证已失效，请重试。").write(response, mapper);
                            } else {
                                var principal = SecurityContextHolder.getContext().getAuthentication();
                                if (principal != null && principal.getPrincipal() instanceof AuthService.Session session) {
                                    accounts.audit(session.id(), "ACCESS_DENIED", "API", null, false, "ACCESS_DENIED");
                                }
                                ApiError.denied().write(response, mapper);
                            }
                        }))
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/teacher/**").hasRole("TEACHER")
                        .requestMatchers("/api/student/**").hasRole("STUDENT")
                        .requestMatchers("/api/campus/**").hasAnyRole("ADMIN", "TEACHER", "STUDENT")
                        .anyRequest().denyAll())
                .addFilterBefore(new SessionFilter(auth, mapper), AuthorizationFilter.class);
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsSource(@Value("${app.frontend-origin}") String origin,
                                       @Value("${server.address}") String address,
                                       @Value("${server.servlet.session.cookie.secure}") boolean secure) {
        if (!secure && !Set.of("127.0.0.1", "::1", "localhost").contains(address)) {
            throw new IllegalStateException("对外监听时必须启用 Secure 会话 Cookie 并配置 HTTPS。");
        }
        var configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(origin));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN"));
        configuration.setAllowCredentials(true);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}

@Configuration
class CsrfConfiguration {
    @Bean
    CsrfTokenRepository tokens() { return new HttpSessionCsrfTokenRepository(); }
}

class SessionFilter extends OncePerRequestFilter {
    private final AuthService auth;
    private final ObjectMapper mapper;
    private final RateLimits rates = new RateLimits();

    SessionFilter(AuthService auth, ObjectMapper mapper) {
        this.auth = auth;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String path = request.getServletPath();
        response.setHeader("Cache-Control", "no-store");
        try {
            if ("POST".equals(request.getMethod()) && path.equals("/api/auth/login")) {
                rates.consume("login:" + request.getRemoteAddr(), 20, 300);
            } else if ("POST".equals(request.getMethod()) && (path.contains("/mfa/") || path.contains("/totp/"))) {
                rates.consume("mfa:" + request.getRemoteAddr(), 10, 300);
            }
            if (request.getContentLengthLong() > 65_536) throw new ApiError(413, "BODY_TOO_LARGE", "提交内容过大。");
            var session = request.getSession(false);
            if (session != null && session.getAttribute(AuthService.SESSION) instanceof AuthService.Session identity
                    && !Set.of("/api/auth/login", "/api/auth/logout", "/api/auth/csrf").contains(path)) {
                try {
                    auth.valid(identity, false);
                } catch (ApiError error) {
                    session.invalidate();
                    throw error;
                }
                String role = AuthService.READY.equals(identity.state()) ? "ROLE_" + identity.role() : "ROLE_FLOW";
                var authentication = UsernamePasswordAuthenticationToken.authenticated(identity, null,
                        List.of(new SimpleGrantedAuthority(role)));
                SecurityContextHolder.getContext().setAuthentication(authentication);
                if ("GET".equals(request.getMethod()) && !path.startsWith("/api/auth/")) {
                    rates.consume("read:" + identity.id(), 120, 60);
                }
            }
            chain.doFilter(request, response);
        } catch (ApiError error) {
            error.write(response, mapper);
        } catch (org.springframework.dao.DataAccessException error) {
            new ApiError(503, "DATABASE_UNAVAILABLE", "数据库暂时不可用，请稍后重试。").write(response, mapper);
        }
    }
}

class RateLimits {
    private record Window(long expires, int count) {}
    private final LinkedHashMap<String, Window> windows = new LinkedHashMap<>();

    synchronized void consume(String key, int limit, int seconds) {
        long now = System.currentTimeMillis();
        Window window = windows.get(key);
        if (window == null || now >= window.expires()) {
            if (windows.size() >= 10_000) windows.values().removeIf(value -> now >= value.expires());
            if (!windows.containsKey(key) && windows.size() >= 10_000) throw ApiError.rate();
            windows.put(key, new Window(now + seconds * 1_000L, 1));
            return;
        }
        if (window.count() >= limit) throw ApiError.rate();
        windows.put(key, new Window(window.expires(), window.count() + 1));
    }
}

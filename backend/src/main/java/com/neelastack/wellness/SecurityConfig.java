package com.neelastack.wellness;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
                // Stateless API with no cookies; the only admin routes are reads.
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/admin/**").authenticated()
                        .anyRequest().permitAll())
                .httpBasic(Customizer.withDefaults())
                .build();
    }
}

/**
 * Per-address limit on public sign-ups and admin attempts. In memory, so per instance.
 * X-Real-IP is trustworthy only because nginx sets it and the API port is not published.
 */
@Component
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
class RateLimitFilter extends OncePerRequestFilter {
    private record Window(long minute, int count) {}

    private final Map<String, Window> hits = new ConcurrentHashMap<>();
    private final int limit;

    RateLimitFilter(@Value("${app.rate-limit-per-minute}") int limit) {
        this.limit = limit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        boolean guarded = req.getMethod().equals("POST") || req.getRequestURI().startsWith("/api/admin");
        if (guarded) {
            String ip = req.getHeader("X-Real-IP") != null ? req.getHeader("X-Real-IP") : req.getRemoteAddr();
            long minute = System.currentTimeMillis() / 60_000;
            if (hits.size() > 10_000) {
                hits.clear();
            }
            Window w = hits.merge(ip, new Window(minute, 1),
                    (old, fresh) -> old.minute() == minute ? new Window(minute, old.count() + 1) : fresh);
            if (w.count() > limit) {
                res.setStatus(429);
                return;
            }
        }
        chain.doFilter(req, res);
    }
}

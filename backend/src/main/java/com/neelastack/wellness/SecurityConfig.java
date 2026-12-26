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
                // No cookies, no CORS, and no Basic challenge header (so browsers never cache the
                // login): another website cannot act as the admin.
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/admin/**").authenticated()
                        .anyRequest().permitAll())
                .httpBasic(b -> b.authenticationEntryPoint((req, res, e) -> res.setStatus(401)))
                .build();
    }
}

/**
 * Per-address limits on public sign-ups and on failed admin logins. In memory, so per instance.
 * X-Real-IP is trustworthy only because nginx sets it and the API port is not published.
 */
@Component
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
class RateLimitFilter extends OncePerRequestFilter {
    private record Window(long minute, int count) {}

    private final Map<String, Window> hits = new ConcurrentHashMap<>();
    private final int signups;
    private final int failedLogins;

    RateLimitFilter(
            @Value("${app.rate-limit-per-minute}") int signups,
            @Value("${app.failed-logins-per-minute}") int failedLogins) {
        this.signups = signups;
        this.failedLogins = failedLogins;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String ip = req.getHeader("X-Real-IP") != null ? req.getHeader("X-Real-IP") : req.getRemoteAddr();
        long minute = System.currentTimeMillis() / 60_000;
        if (hits.size() > 10_000) {
            hits.clear();
        }
        boolean admin = req.getRequestURI().startsWith("/api/admin");
        if (admin) {
            Window failed = hits.get("login " + ip);
            if (failed != null && failed.minute() == minute && failed.count() >= failedLogins) {
                res.setStatus(429);
                return;
            }
        } else if (req.getMethod().equals("POST")
                // Razorpay's webhook is authenticated by its signature and must not be throttled.
                && !req.getRequestURI().equals("/api/payments/webhook")
                && count("signup " + ip, minute) > signups) {
            res.setStatus(429);
            return;
        }
        chain.doFilter(req, res);
        if (admin && res.getStatus() == 401) {
            count("login " + ip, minute);
        }
    }

    private int count(String key, long minute) {
        return hits.merge(key, new Window(minute, 1),
                (old, fresh) -> old.minute() == minute ? new Window(minute, old.count() + 1) : fresh).count();
    }
}

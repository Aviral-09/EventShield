package com.eventshield.config;

import com.eventshield.repository.AccountRepository;
import com.eventshield.repository.ProducerRepository;
import com.eventshield.util.Crypto;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
    // Existing Basic-auth scripts remain available only for explicitly seeded demo users.
    @Bean
    UserDetailsService users(AccountRepository accounts) {
        return username -> accounts.find(username).filter(a -> a.demo())
                .map(a -> User.withUsername(a.username()).password(a.passwordHash())
                        .roles(a.role(), "DEMO").build())
                .orElseThrow(() -> new UsernameNotFoundException("Unknown demo user"));
    }

    @Bean
    BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, ProducerRepository producers,
            AccountRepository accounts) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(
                        "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'")))
                .authorizeHttpRequests(r -> r
                        .requestMatchers("/", "/index.html", "/app.js", "/style.css", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register").permitAll()
                        .requestMatchers("/api/v1/events").hasRole("PRODUCER")
                        .requestMatchers("/api/v1/auth/me", "/api/v1/auth/logout").hasAnyRole("ADMIN", "VIEWER")
                        .requestMatchers("/api/v1/auth/producer-key").hasRole("ADMIN")
                        .requestMatchers("/actuator/metrics/**").hasRole("DEMO")
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/**").hasAnyRole("ADMIN", "VIEWER")
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .httpBasic(b -> {})
                .addFilterBefore(new BearerFilter(producers, accounts), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    static class BearerFilter extends OncePerRequestFilter {
        private final ProducerRepository producers;
        private final AccountRepository accounts;

        BearerFilter(ProducerRepository producers, AccountRepository accounts) {
            this.producers = producers;
            this.accounts = accounts;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            String path = request.getServletPath();
            return !path.equals("/api/v1/events") && !path.startsWith("/api/v1/admin/")
                    && !path.equals("/api/v1/auth/me") && !path.equals("/api/v1/auth/logout")
                    && !path.equals("/api/v1/auth/producer-key");
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            String header = req.getHeader("Authorization");
            boolean ingest = req.getServletPath().equals("/api/v1/events");
            if (!ingest && (header == null || !header.startsWith("Bearer "))) {
                chain.doFilter(req, res);
                return;
            }
            if (header == null || !header.startsWith("Bearer ") || header.length() > 512) {
                res.sendError(401);
                return;
            }
            String token = header.substring(7);
            try {
                if (ingest) {
                    var ids = producers.findEnabledByKeyHash(Crypto.hash(token));
                    if (ids.isEmpty()) {
                        res.sendError(401);
                        return;
                    }
                    authenticate(ids.getFirst().toString(), List.of(new SimpleGrantedAuthority("ROLE_PRODUCER")));
                } else {
                    if (!token.startsWith("es_session_")) {
                        res.sendError(401);
                        return;
                    }
                    var account = accounts.findSession(Crypto.hash(token));
                    if (account.isEmpty()) {
                        res.sendError(401);
                        return;
                    }
                    var a = account.get();
                    var roles = new ArrayList<SimpleGrantedAuthority>();
                    roles.add(new SimpleGrantedAuthority("ROLE_" + a.role()));
                    if (a.demo()) roles.add(new SimpleGrantedAuthority("ROLE_DEMO"));
                    authenticate(a.username(), roles);
                }
                chain.doFilter(req, res);
            } catch (org.springframework.dao.DataAccessException e) {
                if (!res.isCommitted()) res.sendError(503);
            }
        }

        private void authenticate(String name, List<SimpleGrantedAuthority> roles) {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(name, null, roles));
        }
    }
}

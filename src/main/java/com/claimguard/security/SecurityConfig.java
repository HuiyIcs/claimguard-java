package com.claimguard.security;

import com.auth0.jwt.exceptions.JWTVerificationException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain security(HttpSecurity http, Tokens tokens,
            @org.springframework.beans.factory.annotation.Value("${claimguard.desktop:false}") boolean desktop) throws Exception {
        // Browser credentials are sent only via explicit Authorization headers.
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable())
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> res.setStatus(401))
                        .accessDeniedHandler((req, res, ex) -> res.setStatus(403)))
                .authorizeHttpRequests(a -> {
                    if (desktop) {
                        a.requestMatchers(HttpMethod.GET, "/", "/index.html", "/employee.html").permitAll();
                    }
                    a
                        .requestMatchers(HttpMethod.POST, "/api/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers("/api/notices", "/api/notices/*/read")
                            .hasAnyRole("EMPLOYEE","FINANCE","MANAGER","DIRECTOR")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,"/api/me","/api/policies","/api/search").authenticated()
                        .requestMatchers(HttpMethod.GET,"/api/monitor").hasAnyRole("FINANCE","ADMIN","DIRECTOR")
                        .requestMatchers(HttpMethod.POST, "/api/claims","/api/applications","/api/ocr","/api/claims/*/resubmit","/api/claims/*/withdraw").hasRole("EMPLOYEE")
                        .requestMatchers(HttpMethod.GET, "/api/claims/*/receipt-matches")
                            .hasAnyRole("FINANCE", "DIRECTOR")
                        .requestMatchers(HttpMethod.GET, "/api/claims", "/api/claims/*", "/api/claims/*/feedback",
                                "/api/claims/*/receipts","/api/claims/*/receipts/*")
                            .hasAnyRole("EMPLOYEE","FINANCE","MANAGER","DIRECTOR")
                        .requestMatchers("/api/claims/*/decision","/api/claims/*/audit", "/api/claims/*/audit/verify")
                            .hasAnyRole("FINANCE","MANAGER","DIRECTOR")
                        .requestMatchers("/api/reviews/**","/api/claims/*/checkpoints", "/api/claims/*/review","/api/claims/*/retry").hasRole("FINANCE")
                        .anyRequest().denyAll();
                })
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                            throws ServletException, IOException {
                        String header = req.getHeader("Authorization");
                        if (header != null && header.startsWith("Bearer ")) {
                            try {
                                SecurityContextHolder.getContext().setAuthentication(tokens.authenticate(header.substring(7)));
                            } catch (JWTVerificationException ex) {
                                res.setStatus(401);
                                return;
                            }
                        }
                        chain.doFilter(req, res);
                    }
                }, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}


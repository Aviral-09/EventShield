package com.eventreceiver.config;

import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class ReceiverSecurity {
    @Bean
    BCryptPasswordEncoder encoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(
            @Value("${receiver.control-password}") String password, BCryptPasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(
                User.withUsername("receiver")
                        .password(encoder.encode(password))
                        .roles("ADMIN")
                        .build());
    }

   @Bean
SecurityFilterChain chain(HttpSecurity http,
        @Value("${RECEIVER_DEMO_CONTROLS_ENABLED:true}") boolean demoControlsEnabled)
        throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(r -> {
                r.requestMatchers("/webhooks", "/actuator/health").permitAll();
                if (demoControlsEnabled) {
                    r.requestMatchers("/demo/**").hasRole("ADMIN");
                } else {
                    r.requestMatchers("/demo/**").denyAll();
                }
                r.anyRequest().denyAll();
            })
            .httpBasic(b -> {})
            .build();
}
}

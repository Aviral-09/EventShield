package com.eventshield.config;

import com.eventshield.repository.AccountRepository;
import com.eventshield.repository.ProducerRepository;
import com.eventshield.util.Crypto;
import java.net.URI;
import java.util.UUID;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
public class DemoSetup {
    static final UUID A = UUID.fromString("a1000000-0000-0000-0000-000000000001");
    static final UUID B = UUID.fromString("b1000000-0000-0000-0000-000000000002");
    static final UUID DEST = UUID.fromString("d1000000-0000-0000-0000-000000000001");

    @Bean
    ApplicationRunner seed(ProducerRepository db, AccountRepository accounts,
            BCryptPasswordEncoder encoder, ShieldConfig config) {
        return args -> {
            URI url = URI.create(config.receiverUrl());
            if (!("http".equals(url.getScheme()) || "https".equals(url.getScheme()))
                    || url.getHost() == null || url.getUserInfo() != null || url.getFragment() != null) {
                throw new IllegalArgumentException("Invalid configured receiver URL");
            }

            if (!config.demoEnabled()) {
                accounts.disableDemoAccounts();
                db.setEnabled(A, false);
                db.setEnabled(B, false);
                return;
            }

            db.seedProducer(A, "Demo producer A", Crypto.hash(config.producerKey()));
            db.seedProducer(B, "Demo producer B", Crypto.hash(config.producerBKey()));
            db.setEnabled(A, true);
            db.setEnabled(B, true);
            db.seedDestination(DEST, A, "Demo receiver", config.receiverUrl());
            accounts.seedDemo("operator", encoder.encode(config.adminPassword()), A, "ADMIN");
            accounts.seedDemo("viewer", encoder.encode(config.viewerPassword()), A, "VIEWER");
            accounts.seedDemo("operator-b", encoder.encode(config.adminBPassword()), B, "ADMIN");
        };
    }
}

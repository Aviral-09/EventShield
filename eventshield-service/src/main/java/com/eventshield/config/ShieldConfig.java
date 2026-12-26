package com.eventshield.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import jakarta.validation.constraints.*;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("shield")
@Validated
public record ShieldConfig(
        @NotBlank String producerKey,
        @NotBlank String producerBKey,
        @NotBlank String adminPassword,
        @NotBlank String viewerPassword,
        @NotBlank String adminBPassword,
        @NotBlank String receiverUrl,
        @NotBlank String signingSecret,
        boolean workerEnabled,
        boolean demoEnabled,
        @Min(10) long pollMs,
        @Min(1) @Max(64) int poolSize,
        @Min(1) @Max(20) int maxAttempts,
        @Min(1) long baseDelayMs,
        @Min(1) long maxDelayMs,
        @Min(100) long httpTimeoutMs,
        @Min(1000) long leaseMs) {
    public ShieldConfig {
        if (leaseMs <= httpTimeoutMs + 500)
            throw new IllegalArgumentException("Lease must exceed HTTP timeout plus margin");
        if (maxDelayMs < baseDelayMs) throw new IllegalArgumentException("Invalid retry delays");
    }
}

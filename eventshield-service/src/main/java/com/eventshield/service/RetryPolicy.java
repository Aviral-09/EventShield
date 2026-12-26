package com.eventshield.service;

import com.eventshield.config.ShieldConfig;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

@Component
public class RetryPolicy {
    private final ShieldConfig c;

    public RetryPolicy(ShieldConfig c) {
        this.c = c;
    }

    public boolean retryable(Integer code) {
        return code == null || code == 408 || code == 425 || code == 429 || code >= 500;
    }

    public long delay(int count, String retryAfter) {
        long base =
                Math.min(
                        c.maxDelayMs(),
                        c.baseDelayMs() * (1L << Math.min(20, Math.max(0, count - 1))));
        long jitter = ThreadLocalRandom.current().nextLong(Math.max(1, base / 5 + 1));
        long after = 0;
        try {
            after = Math.multiplyExact(Long.parseLong(retryAfter), 1000);
        } catch (Exception e) {
            try {
                after =
                        Duration.between(
                                        Instant.now(),
                                        ZonedDateTime.parse(
                                                        retryAfter,
                                                        DateTimeFormatter.RFC_1123_DATE_TIME)
                                                .toInstant())
                                .toMillis();
            } catch (Exception ignored) {
            }
        }
        return Math.min(c.maxDelayMs(), Math.max(base + jitter, after));
    }
}

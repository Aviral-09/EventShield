package com.eventshield.worker;

import com.eventshield.repository.DeliveryStore;
import com.eventshield.config.ShieldConfig;
import com.eventshield.util.Crypto;
import com.eventshield.dto.DeliveryJob;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.concurrent.*;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class DeliveryWorker {
    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);
    private final DeliveryStore store;
    private final ShieldConfig c;
    private final HttpClient client;
    private final ExecutorService executor;
    private final Semaphore slots;

    public DeliveryWorker(DeliveryStore store, ShieldConfig c) {
        this.store = store;
        this.c = c;
        this.slots = new Semaphore(c.poolSize());
        this.executor = Executors.newFixedThreadPool(c.poolSize());
        this.client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.min(2000, c.httpTimeoutMs())))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
    }

    @Scheduled(fixedDelayString = "${shield.poll-ms}")
    public void poll() {
        if (!c.workerEnabled()) return;
        try {
            store.recoverExpired();
            int available = slots.availablePermits();
            if (available == 0 || !slots.tryAcquire(available)) return;
            try {
                var jobs = store.claim(available);
                slots.release(available - jobs.size());
                for (var job : jobs) {
                    executor.submit(
                            () -> {
                                try {
                                    deliver(job);
                                } catch (Exception e) {
                                    log.warn("Delivery processing interrupted for {}", job.id());
                                } finally {
                                    slots.release();
                                }
                            });
                }
            } catch (Exception e) {
                slots.release(available);
                throw e;
            }
        } catch (Exception e) {
            log.warn("Worker poll unavailable: {}", e.getClass().getSimpleName());
        }
    }

    public void deliver(DeliveryJob job) {
        long started = System.nanoTime();
        Integer status = null;
        String error = null, after = null;
        try {
            if (!job.target().equals(c.receiverUrl()) || !job.keyRef().equals("demo-v1")) {
                store.finish(job, 403, "DESTINATION_NOT_APPROVED", 0, null);
                return;
            }
            String ts = Long.toString(Instant.now().getEpochSecond());
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(job.target()))
                            .timeout(Duration.ofMillis(c.httpTimeoutMs()))
                            .header("Content-Type", "application/json")
                            .header("X-Event-Id", job.eventId().toString())
                            .header("X-Delivery-Id", job.id().toString())
                            .header("Idempotency-Key", job.id().toString())
                            .header("X-Signature-Timestamp", ts)
                            .header(
                                    "X-Signature",
                                    Crypto.sign(c.signingSecret(), ts + "." + job.body()))
                            .POST(HttpRequest.BodyPublishers.ofString(job.body()))
                            .build();
            HttpResponse<Void> response =
                    client.send(request, HttpResponse.BodyHandlers.discarding());
            status = response.statusCode();
            after = response.headers().firstValue("Retry-After").orElse(null);
            if (status < 200 || status >= 300) error = "HTTP_" + status;
        } catch (HttpTimeoutException e) {
            error = "TIMEOUT";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "INTERRUPTED";
        } catch (Exception e) {
            error = "NETWORK_FAILURE";
        }
        long latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        boolean applied = store.finish(job, status, error, latency, after);
        log.info(
                "delivery={} attempt={} result={} committed={}",
                job.id(),
                job.attempt(),
                status == null ? error : status,
                applied);
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}

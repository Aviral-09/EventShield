package com.eventshield.repository;

import com.eventshield.config.ShieldConfig;
import com.eventshield.service.RetryPolicy;
import com.eventshield.dto.DeliveryJob;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import io.micrometer.core.instrument.MeterRegistry;

@Repository
public class DeliveryStore {
    final JdbcTemplate db;
    final ShieldConfig c;
    final RetryPolicy policy;
    final MeterRegistry metrics;

    public DeliveryStore(
            JdbcTemplate db, ShieldConfig c, RetryPolicy policy, MeterRegistry metrics) {
        this.db = db;
        this.c = c;
        this.policy = policy;
        this.metrics = metrics;
    }

    @Transactional
    public List<DeliveryJob> claim(int slots) {
        if (slots <= 0) return List.of();
        var rows =
                db.queryForList(
                        """
     SELECT d.id,d.event_id,d.target_url_snapshot,d.key_ref_snapshot,d.attempts_total,d.attempts_in_cycle,e.payload::text AS body
     FROM deliveries d JOIN events e ON e.id=d.event_id
     WHERE d.status IN ('PENDING','RETRY_WAIT') AND d.next_attempt_at<=now()
     ORDER BY d.next_attempt_at,d.id LIMIT ? FOR UPDATE OF d SKIP LOCKED
     """,
                        slots);
        List<DeliveryJob> result = new ArrayList<>();
        for (var r : rows) {
            UUID id = (UUID) r.get("id"), token = UUID.randomUUID();
            int attempt = (Integer) r.get("attempts_total") + 1,
                    cycle = (Integer) r.get("attempts_in_cycle") + 1;
            db.update(
                    "UPDATE deliveries SET status='IN_FLIGHT',claim_token=?,lease_until=now()+(? * interval '1 millisecond'),attempts_total=?,attempts_in_cycle=?,updated_at=now() WHERE id=?",
                    token,
                    c.leaseMs(),
                    attempt,
                    cycle,
                    id);
            db.update(
                    "INSERT INTO delivery_attempts(id,delivery_id,attempt_no,outcome) VALUES(?,?,?,'STARTED')",
                    UUID.randomUUID(),
                    id,
                    attempt);
            result.add(
                    new DeliveryJob(
                            id,
                            token,
                            (UUID) r.get("event_id"),
                            (String) r.get("target_url_snapshot"),
                            (String) r.get("key_ref_snapshot"),
                            (String) r.get("body"),
                            attempt,
                            cycle));
        }
        return result;
    }

    @Transactional
    public boolean finish(
            DeliveryJob job, Integer code, String error, long latency, String retryAfter) {
        boolean ok = code != null && code >= 200 && code < 300;
        boolean retry = !ok && policy.retryable(code) && job.cycle() < c.maxAttempts();
        String state = ok ? "DELIVERED" : retry ? "RETRY_WAIT" : "DEAD";
        String outcome = ok ? "SUCCESS" : retry ? "RETRY" : "TERMINAL";
        int updated =
                db.update(
                        """
   UPDATE deliveries SET status=?,claim_token=NULL,lease_until=NULL,updated_at=now(),
     next_attempt_at=now()+(? * interval '1 millisecond'),delivered_at=CASE WHEN ? THEN now() ELSE delivered_at END,
     last_error=? WHERE id=? AND status='IN_FLIGHT' AND claim_token=?
   """,
                        state,
                        retry ? policy.delay(job.cycle(), retryAfter) : 0,
                        ok,
                        error,
                        job.id(),
                        job.token());
        if (updated == 0) return false;
        db.update(
                "UPDATE delivery_attempts SET outcome=?,finished_at=now(),http_status=?,latency_ms=?,error_code=? WHERE delivery_id=? AND attempt_no=?",
                outcome,
                code,
                latency,
                error,
                job.id(),
                job.attempt());
        metrics.counter("shield.attempts", "outcome", outcome).increment();
        return true;
    }

    @Transactional
    public int recoverExpired() {
        var expired =
                db.queryForList(
                        "SELECT id,attempts_total,attempts_in_cycle FROM deliveries WHERE status='IN_FLIGHT' AND lease_until<=now() LIMIT 100 FOR UPDATE SKIP LOCKED");
        for (var row : expired) {
            UUID id = (UUID) row.get("id");
            int cycle = (Integer) row.get("attempts_in_cycle");
            boolean retry = cycle < c.maxAttempts();
            db.update(
                    "UPDATE delivery_attempts SET outcome='UNKNOWN',finished_at=now(),error_code='LEASE_EXPIRED' WHERE delivery_id=? AND attempt_no=? AND outcome='STARTED'",
                    id,
                    row.get("attempts_total"));
            db.update(
                    "UPDATE deliveries SET status=?,claim_token=NULL,lease_until=NULL,next_attempt_at=now()+(? * interval '1 millisecond'),last_error='LEASE_EXPIRED',updated_at=now() WHERE id=?",
                    retry ? "RETRY_WAIT" : "DEAD",
                    retry ? policy.delay(cycle, null) : 0,
                    id);
            metrics.counter("shield.attempts", "outcome", "UNKNOWN").increment();
        }
        return expired.size();
    }
}

package com.eventreceiver.controller;

import com.eventreceiver.service.EffectService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ReceiverController {
    enum Mode {
        OK,
        FAIL_503,
        FAIL_400,
        RATE_LIMIT,
        TIMEOUT_AFTER_COMMIT
    }

    private final AtomicReference<Mode> mode = new AtomicReference<>(Mode.OK);
    private final EffectService effects;
    private final String secret;
    private final long timeout;

    public ReceiverController(
            EffectService effects,
            @Value("${receiver.signing-secret}") String secret,
            @Value("${receiver.timeout-ms}") long timeout) {
        this.effects = effects;
        this.secret = secret;
        this.timeout = timeout;
    }

    @PostMapping(value = "/webhooks", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> webhook(
            HttpServletRequest req,
            @RequestHeader("Idempotency-Key") UUID key,
            @RequestHeader("X-Delivery-Id") UUID delivery,
            @RequestHeader("X-Event-Id") UUID event,
            @RequestHeader("X-Signature-Timestamp") String ts,
            @RequestHeader("X-Signature") String signed)
            throws Exception {
        byte[] raw = req.getInputStream().readNBytes(65537);
        if (raw.length > 65536) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        String body = new String(raw, StandardCharsets.UTF_8);
        try {
            long time = Long.parseLong(ts), now = Instant.now().getEpochSecond();
            if (time < now - 300
                    || time > now + 300
                    || !key.equals(delivery)
                    || !MessageDigest.isEqual(
                            signature(ts + "." + body).getBytes(StandardCharsets.US_ASCII),
                            signed.getBytes(StandardCharsets.US_ASCII)))
                throw new IllegalArgumentException();
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid signature");
        }
        Mode m = mode.get();
        if (m == Mode.FAIL_503) return ResponseEntity.status(503).build();
        if (m == Mode.FAIL_400) return ResponseEntity.badRequest().build();
        if (m == Mode.RATE_LIMIT)
            return ResponseEntity.status(429).header("Retry-After", "1").build();
        boolean applied =
                effects.apply(
                        key,
                        event,
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)));
        if (m == Mode.TIMEOUT_AFTER_COMMIT && applied) Thread.sleep(timeout);
        return ResponseEntity.ok(Map.of("duplicate", !applied, "deliveryKey", key));
    }

    String signature(String content) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(m.doFinal(content.getBytes(StandardCharsets.UTF_8)));
    }

    @GetMapping("/demo/state")
    Map<String, Object> state() {
        return Map.of(
                "mode", mode.get(), "effectCount", effects.count(), "effects", effects.recent());
    }

    @PutMapping("/demo/mode")
    Map<String, String> mode(@RequestBody Map<String, String> body) {
        try {
            mode.set(Mode.valueOf(body.get("mode")));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown mode");
        }
        return Map.of("mode", mode.get().name());
    }
}

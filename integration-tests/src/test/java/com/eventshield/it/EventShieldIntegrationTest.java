package com.eventshield.it;

import com.eventshield.EventShieldApplication;
import com.eventshield.repository.DeliveryStore;
import com.eventshield.worker.DeliveryWorker;
import com.eventshield.dto.DeliveryJob;
import com.eventreceiver.ReceiverApplication;
import com.fasterxml.jackson.databind.*;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EventShieldIntegrationTest {
    static EmbeddedPostgres pg;
    static ConfigurableApplicationContext shield, receiver;
    static JdbcTemplate db, receiverDb;
    static DeliveryStore store;
    static DeliveryWorker worker;
    static String base, receiverBase;
    static final String KEY = "local-producer-key-a", KEYB = "local-producer-key-b";
    static final String ADMIN = basic("operator:local-admin-password"),
            VIEWER = basic("viewer:local-viewer-password"),
            ADMINB = basic("operator-b:local-admin-b-password"),
            RECEIVER = basic("receiver:local-receiver-password");
    static final HttpClient HTTP =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    static final ObjectMapper JSON = new ObjectMapper();

    @BeforeAll
    static void launch() throws Exception {
        pg = EmbeddedPostgres.builder().setServerConfig("unix_socket_directories", "").start();
        try (Connection c = pg.getPostgresDatabase().getConnection();
                Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE eventshield");
            s.execute("CREATE DATABASE eventreceiver");
        }
        receiver =
                new SpringApplicationBuilder(ReceiverApplication.class)
                        .run(
                                "--spring.config.name=receiver-application",
                                "--server.port=0",
                                "--spring.datasource.url="
                                        + pg.getJdbcUrl("postgres", "eventreceiver"),
                                "--spring.datasource.username=postgres",
                                "--spring.datasource.password=",
                                "--receiver.timeout-ms=1600");
        receiverBase = "http://127.0.0.1:" + port(receiver);
        receiverDb = receiver.getBean(JdbcTemplate.class);
        startShield(false);
    }

    static void startShield(boolean enabled) {
        startShield(enabled, true);
    }

    static void startShield(boolean enabled, boolean demoEnabled) {
        shield =
                new SpringApplicationBuilder(EventShieldApplication.class)
                        .run(
                                "--spring.config.name=shield-application",
                                "--server.port=0",
                                "--spring.datasource.url="
                                        + pg.getJdbcUrl("postgres", "eventshield"),
                                "--spring.datasource.username=postgres",
                                "--spring.datasource.password=",
                                "--shield.receiver-url=" + receiverBase + "/webhooks",
                                "--shield.worker-enabled=" + enabled,
                                "--shield.demo-enabled=" + demoEnabled,
                                "--shield.poll-ms=100",
                                "--shield.http-timeout-ms=600",
                                "--shield.lease-ms=2000",
                                "--shield.base-delay-ms=50",
                                "--shield.max-delay-ms=100",
                                "--shield.max-attempts=5");
        base = "http://127.0.0.1:" + port(shield);
        db = shield.getBean(JdbcTemplate.class);
        store = shield.getBean(DeliveryStore.class);
        worker = shield.getBean(DeliveryWorker.class);
    }

    static int port(ConfigurableApplicationContext ctx) {
        return ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
    }

    @AfterAll
    static void close() throws Exception {
        if (shield != null) shield.close();
        if (receiver != null) receiver.close();
        if (pg != null) pg.close();
    }

    @BeforeEach
    void reset() throws Exception {
        mode("OK");
        db.update("DELETE FROM audit_log");
        db.update("DELETE FROM delivery_attempts");
        db.update("DELETE FROM deliveries");
        db.update("DELETE FROM events");
        db.update("DELETE FROM destinations WHERE id<>'d1000000-0000-0000-0000-000000000001'");
        db.update("UPDATE destinations SET enabled=true");
        receiverDb.update("DELETE FROM receiver_effects");
    }

    static String basic(String s) {
        return "Basic " + Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    static String payload(String id) {
        return "{\"eventId\":\""
                + id
                + "\",\"type\":\"payment.succeeded\",\"occurredAt\":\"2026-12-24T10:00:00Z\",\"data\":{\"amountMinor\":49900,\"currency\":\"INR\"}}";
    }

    static HttpResponse<String> req(String method, String url, String auth, String body)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10));
        if (auth != null) request.header("Authorization", auth);
        if (body != null) request.header("Content-Type", "application/json");
        return HTTP.send(
                request.method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> send(String body, String key) throws Exception {
        return req("POST", base + "/api/v1/events", "Bearer " + key, body);
    }

    static UUID accept(String id) throws Exception {
        var r = send(payload(id), KEY);
        assertEquals(202, r.statusCode(), r.body());
        return UUID.fromString(JSON.readTree(r.body()).get("id").asText());
    }

    static UUID delivery(UUID event) {
        return db.queryForObject("SELECT id FROM deliveries WHERE event_id=?", UUID.class, event);
    }

    static String state(UUID id) {
        return db.queryForObject("SELECT status FROM deliveries WHERE id=?", String.class, id);
    }

    static long effects() {
        return receiverDb.queryForObject("SELECT count(*) FROM receiver_effects", Long.class);
    }

    static void mode(String m) throws Exception {
        var r = req("PUT", receiverBase + "/demo/mode", RECEIVER, "{\"mode\":\"" + m + "\"}");
        assertEquals(200, r.statusCode(), r.body());
    }

    static void due() throws Exception {
        Thread.sleep(170);
    }

    static DeliveryJob claim() throws Exception {
        var jobs = store.claim(1);
        assertEquals(1, jobs.size());
        return jobs.getFirst();
    }

    @Test
    @Order(1)
    void durableIngestionAndHappyDelivery() throws Exception {
        UUID event = accept("happy");
        UUID d = delivery(event);
        assertEquals("PENDING", state(d));
        worker.deliver(claim());
        assertEquals("DELIVERED", state(d));
        assertEquals(1, effects());
        assertEquals(
                200, req("GET", base + "/api/v1/admin/events/" + event, ADMIN, null).statusCode());
        assertEquals(
                200,
                req("GET", base + "/api/v1/admin/deliveries/" + d + "/attempts", ADMIN, null)
                        .statusCode());
        assertEquals(200, req("GET", base + "/", null, null).statusCode());
    }

    @Test
    @Order(2)
    void concurrentDeduplicationAndScope() throws Exception {
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<HttpResponse<String>>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) calls.add(() -> send(payload("dup"), KEY));
            var results = pool.invokeAll(calls);
            Set<String> ids = new HashSet<>();
            int fresh = 0;
            for (var future : results) {
                var r = future.get();
                assertTrue(r.statusCode() == 200 || r.statusCode() == 202, r.body());
                if (r.statusCode() == 202) fresh++;
                ids.add(JSON.readTree(r.body()).get("id").asText());
            }
            assertEquals(1, fresh);
            assertEquals(1, ids.size());
            assertEquals(1L, db.queryForObject("SELECT count(*) FROM deliveries", Long.class));
            assertEquals(409, send(payload("dup").replace("49900", "1"), KEY).statusCode());
            var b = send(payload("dup"), KEYB);
            assertEquals(202, b.statusCode());
            assertEquals(0, JSON.readTree(b.body()).get("routeCount").asInt());
            assertEquals(
                    404,
                    req("GET", base + "/api/v1/admin/events/" + ids.iterator().next(), ADMINB, null)
                            .statusCode());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Order(3)
    void retryTemporaryFailureAndLostAcknowledgement() throws Exception {
        UUID d = delivery(accept("retry"));
        mode("FAIL_503");
        worker.deliver(claim());
        assertEquals("RETRY_WAIT", state(d));
        assertEquals(0, effects());
        due();
        mode("OK");
        worker.deliver(claim());
        assertEquals("DELIVERED", state(d));
        assertEquals(1, effects());
        UUID d2 = delivery(accept("lost-ack"));
        mode("TIMEOUT_AFTER_COMMIT");
        worker.deliver(claim());
        assertEquals("RETRY_WAIT", state(d2));
        assertEquals(2, effects());
        due();
        worker.deliver(claim());
        assertEquals("DELIVERED", state(d2));
        assertEquals(2, effects());
    }

    @Test
    @Order(4)
    void parallelClaimsAndExpiredLeaseFencing() throws Exception {
        for (int i = 0; i < 8; i++) accept("parallel-" + i);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var f1 = pool.submit(() -> store.claim(4));
            var f2 = pool.submit(() -> store.claim(4));
            var one = f1.get();
            var two = f2.get();
            Set<UUID> ids = new HashSet<>();
            one.forEach(x -> assertTrue(ids.add(x.id())));
            two.forEach(x -> assertTrue(ids.add(x.id())));
            assertEquals(8, ids.size());
            var old = one.getFirst();
            db.update(
                    "UPDATE deliveries SET lease_until=now()-interval '1 second' WHERE id=?",
                    old.id());
            assertEquals(1, store.recoverExpired());
            due();
            var fresh = claim();
            assertEquals(old.id(), fresh.id());
            assertNotEquals(old.token(), fresh.token());
            assertFalse(store.finish(old, 200, null, 1, null));
            worker.deliver(fresh);
            assertEquals("DELIVERED", state(old.id()));
            assertEquals(
                    "UNKNOWN",
                    db.queryForObject(
                            "SELECT outcome FROM delivery_attempts WHERE delivery_id=? AND attempt_no=1",
                            String.class,
                            old.id()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Order(5)
    void deadLetterReplayAndSecurity() throws Exception {
        UUID d = delivery(accept("dead"));
        mode("FAIL_503");
        for (int i = 0; i < 5; i++) {
            worker.deliver(claim());
            due();
        }
        assertEquals("DEAD", state(d));
        String url = base + "/api/v1/admin/deliveries/" + d + "/replay";
        assertEquals(403, req("POST", url, VIEWER, "{\"reason\":\"test\"}").statusCode());
        mode("OK");
        assertEquals(
                202, req("POST", url, ADMIN, "{\"reason\":\"receiver restored\"}").statusCode());
        worker.deliver(claim());
        assertEquals("DELIVERED", state(d));
        assertEquals(
                6,
                db.queryForObject(
                        "SELECT attempts_total FROM deliveries WHERE id=?", Integer.class, d));
        assertEquals(
                1L,
                db.queryForObject(
                        "SELECT count(*) FROM audit_log WHERE action='REPLAY'", Long.class));
        assertEquals(1, effects());
        var unsigned =
                HttpRequest.newBuilder(URI.create(receiverBase + "/webhooks"))
                        .header("Content-Type", "application/json")
                        .header("X-Event-Id", UUID.randomUUID().toString())
                        .header("Idempotency-Key", d.toString())
                        .header("X-Delivery-Id", d.toString())
                        .header("X-Signature-Timestamp", "1")
                        .header("X-Signature", "invalid")
                        .POST(HttpRequest.BodyPublishers.ofString(payload("fake")))
                        .build();
        assertEquals(401, HTTP.send(unsigned, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(401, send(payload("unauthorized"), "wrong").statusCode());
        assertEquals(400, send("{", KEY).statusCode());
        assertEquals(413, send("x".repeat(65537), KEY).statusCode());
        assertEquals(
                400,
                req(
                                "POST",
                                base + "/api/v1/admin/destinations",
                                ADMIN,
                                "{\"name\":\"blocked\",\"url\":\"http://169.254.169.254/\"}")
                        .statusCode());
        assertEquals(401, req("GET", base + "/api/v1/admin/events", null, null).statusCode());
    }

    @Test
    @Order(6)
    void noRouteAndTerminalFailure() throws Exception {
        mode("FAIL_400");
        UUID d = delivery(accept("terminal"));
        worker.deliver(claim());
        assertEquals("DEAD", state(d));
        assertEquals(
                1,
                db.queryForObject(
                        "SELECT attempts_total FROM deliveries WHERE id=?", Integer.class, d));
        assertEquals(
                200,
                req(
                                "PATCH",
                                base
                                        + "/api/v1/admin/destinations/d1000000-0000-0000-0000-000000000001",
                                ADMIN,
                                "{\"enabled\":false}")
                        .statusCode());
        UUID e = accept("noroute");
        assertEquals(
                0,
                db.queryForObject("SELECT route_count FROM events WHERE id=?", Integer.class, e));
        var r = req("GET", base + "/api/v1/admin/events?status=NO_ROUTE", ADMIN, null);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("noroute"));
    }

    @Test
    @Order(7)
    void rollbackAndScheduledRestartRecovery() throws Exception {
        db.execute("ALTER TABLE deliveries ADD CONSTRAINT fail_test CHECK(false) NOT VALID");
        try {
            assertEquals(503, send(payload("rollback"), KEY).statusCode());
            assertEquals(
                    0L,
                    db.queryForObject(
                            "SELECT count(*) FROM events WHERE external_event_id='rollback'",
                            Long.class));
        } finally {
            db.execute("ALTER TABLE deliveries DROP CONSTRAINT fail_test");
        }
        UUID d = delivery(accept("restart"));
        mode("FAIL_503");
        worker.deliver(claim());
        assertEquals("RETRY_WAIT", state(d));
        shield.close();
        mode("OK");
        startShield(true);
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!state(d).equals("DELIVERED") && System.nanoTime() < until) Thread.sleep(50);
        assertEquals("DELIVERED", state(d));
        assertEquals(1, effects());
    }

    @Test
    @Order(8)
    void benchmarkOneThousandEventsAndDuplicates() throws Exception {
        int unique = 1000, duplicates = 100;
        long start = System.nanoTime();
        List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
        var executor = Executors.newFixedThreadPool(12);
        try {
            List<Callable<Integer>> requests = new ArrayList<>();
            for (int i = 0; i < unique; i++) {
                final int n = i;
                requests.add(
                        () -> {
                            long t = System.nanoTime();
                            var response = send(payload("load-" + n), KEY);
                            latencies.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t));
                            return response.statusCode();
                        });
            }
            for (var r : executor.invokeAll(requests)) assertEquals(202, r.get());
            long ingestMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            requests.clear();
            for (int i = 0; i < duplicates; i++) {
                final int n = i;
                requests.add(() -> send(payload("load-" + n), KEY).statusCode());
            }
            for (var r : executor.invokeAll(requests)) assertEquals(200, r.get());
            var until = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
            while (effects() < unique && System.nanoTime() < until) Thread.sleep(100);
            assertEquals(unique, effects());
            while (db.queryForObject(
                                    "SELECT count(*) FROM deliveries WHERE status='DELIVERED'",
                                    Long.class)
                            < unique
                    && System.nanoTime() < until) Thread.sleep(100);
            assertEquals(
                    unique,
                    db.queryForObject(
                            "SELECT count(*) FROM deliveries WHERE status='DELIVERED'",
                            Long.class));
            assertEquals(unique, db.queryForObject("SELECT count(*) FROM events", Long.class));
            assertEquals(unique, db.queryForObject("SELECT count(*) FROM deliveries", Long.class));
            Collections.sort(latencies);
            long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            System.out.printf(
                    "BENCHMARK unique=%d duplicates=%d ingest_ms=%d end_to_end_ms=%d p50_ms=%d p95_ms=%d effects=%d%n",
                    unique,
                    duplicates,
                    ingestMs,
                    totalMs,
                    latencies.get(unique / 2),
                    latencies.get((int) (unique * .95) - 1),
                    effects());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @Order(9)
    void personalAccountsAndWorkspaceIsolation() throws Exception {
        String authPath = base + "/api/v1/auth";
        String registerA = JSON.writeValueAsString(Map.of(
                "username", "alice", "password", "test-password-alice", "workspaceName", "Alice workspace"));
        String registerB = JSON.writeValueAsString(Map.of(
                "username", "bob", "password", "test-password-bob", "workspaceName", "Bob workspace"));
        var first = req("POST", authPath + "/register", null, registerA);
        var second = req("POST", authPath + "/register", null, registerB);
        assertEquals(201, first.statusCode(), first.body());
        assertEquals(201, second.statusCode(), second.body());
        JsonNode a = JSON.readTree(first.body()), b = JSON.readTree(second.body());
        String aToken = a.get("token").asText(), bToken = b.get("token").asText();
        String aAuth = "Bearer " + aToken, bAuth = "Bearer " + bToken;
        String aKey = a.get("producerKey").asText(), bKey = b.get("producerKey").asText();
        assertNotEquals(a.get("profile").get("workspaceId"), b.get("profile").get("workspaceId"));
        assertEquals(409, req("POST", authPath + "/register", null, registerA.replace("alice", "Alice")).statusCode());
        assertEquals(400, req("POST", authPath + "/register", null,
                registerA.replace("alice", "charlie").replace("test-password-charlie", "short")).statusCode());
        assertEquals(401, req("POST", authPath + "/login", null,
                "{\"username\":\"alice\",\"password\":\"wrong-password\"}").statusCode());
        assertEquals(401, req("GET", authPath + "/me", null, null).statusCode());
        assertEquals(200, req("GET", authPath + "/me", aAuth, null).statusCode());
        assertEquals(401, send(payload("bad-token"), aToken).statusCode());
        assertEquals(401, req("GET", base + "/api/v1/admin/events", "Bearer " + aKey, null).statusCode());
        assertFalse(first.body().contains("test-password-alice"));
        String stored = db.queryForObject("SELECT password_hash FROM accounts WHERE username='alice'", String.class);
        assertTrue(stored.startsWith("$2"));
        assertNotEquals(aToken, db.queryForObject("SELECT token_hash FROM account_sessions WHERE username='alice'", String.class));

        var ea = send(payload("workspace-event"), aKey);
        var eb = send(payload("workspace-event"), bKey);
        assertEquals(202, ea.statusCode());
        assertEquals(202, eb.statusCode());
        String ida = JSON.readTree(ea.body()).get("id").asText();
        String idb = JSON.readTree(eb.body()).get("id").asText();
        assertNotEquals(ida, idb);
        assertEquals(1, JSON.readTree(ea.body()).get("routeCount").asInt());
        assertEquals(200, req("GET", base + "/api/v1/admin/events/" + ida, aAuth, null).statusCode());
        assertEquals(404, req("GET", base + "/api/v1/admin/events/" + ida, bAuth, null).statusCode());
        assertEquals(404, req("GET", base + "/api/v1/admin/events/" + idb, aAuth, null).statusCode());
        String ownDelivery = delivery(UUID.fromString(ida)).toString();
        assertEquals(404, req("GET", base + "/api/v1/admin/deliveries/" + ownDelivery + "/attempts",
                bAuth, null).statusCode());
        assertEquals(404, req("POST", base + "/api/v1/admin/deliveries/" + ownDelivery + "/replay",
                bAuth, "{\"reason\":\"not ours\"}").statusCode());
        var destinations = JSON.readTree(req("GET", base + "/api/v1/admin/destinations", aAuth, null).body());
        String route = destinations.get(0).get("id").asText();
        assertEquals(404, req("PATCH", base + "/api/v1/admin/destinations/" + route, bAuth,
                "{\"enabled\":false}").statusCode());

        // Rotate only Alice's producer key without affecting Bob.
        var rotated = req("POST", authPath + "/producer-key", aAuth, null);
        assertEquals(200, rotated.statusCode(), rotated.body());
        String freshKey = JSON.readTree(rotated.body()).get("producerKey").asText();
        assertNotEquals(aKey, freshKey);
        assertEquals(401, send(payload("old-key"), aKey).statusCode());
        assertEquals(202, send(payload("new-key"), freshKey).statusCode());
        assertEquals(202, send(payload("bob-key"), bKey).statusCode());

        assertEquals(204, req("POST", authPath + "/logout", aAuth, null).statusCode());
        assertEquals(401, req("GET", base + "/api/v1/admin/events", aAuth, null).statusCode());
        var loggedIn = req("POST", authPath + "/login", null,
                "{\"username\":\"Alice\",\"password\":\"test-password-alice\"}");
        assertEquals(200, loggedIn.statusCode(), loggedIn.body());
        JsonNode login = JSON.readTree(loggedIn.body());
        assertTrue(login.get("producerKey").isNull());
        String session = "Bearer " + login.get("token").asText();

        // Restart with demo users disabled; the personal account and data remain.
        shield.close();
        startShield(true, false);
        assertEquals(401, req("GET", base + "/api/v1/admin/events", ADMIN, null).statusCode());
        assertEquals(401, send(payload("disabled-demo"), KEY).statusCode());
        assertEquals(200, req("GET", base + "/api/v1/admin/events/" + ida, session, null).statusCode());
        db.update("UPDATE account_sessions SET expires_at=now()-interval '1 second' WHERE username='alice'");
        assertEquals(401, req("GET", base + "/api/v1/admin/events", session, null).statusCode());
    }
}

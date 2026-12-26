# Verified build and test results

**Date:** 25 December 2026 (India time)  
**Environment:** Linux x86-64 Cloud workspace, Java 21.0.13.1, Maven 3.9.11, Spring Boot 3.5.9, PostgreSQL 14.19 (Zonky embedded native PostgreSQL), four delivery worker threads. Two independent databases were created with Flyway. Both Spring Boot applications were started on loopback HTTP ports.

## Automated test results
8 tests passed, 0 failures, 0 errors, 0 skipped. The test suite took 52.96 seconds.

| Test | Verified behavior |
|---|---|
| Durable ingestion + happy delivery | Accepted event and delivery persisted, receiver ledger effect, admin APIs and dashboard HTTP entry |
| Concurrent duplicate and tenant isolation | Twenty concurrent duplicate POSTs, one accepted event/delivery; conflicting content 409; second tenant isolated |
| Temporary failure and lost acknowledgment | 503 retry succeeds after recovery; timeout after receiver commits produces one effect only |
| Parallel claims and expired lease | Two concurrent claimers get eight unique jobs; expired lease is recorded UNKNOWN; stale completion fenced |
| Dead-letter replay + security | Five failed attempts lead to DEAD, viewer denied replay, authorized replay retains lifetime count; bad API key, malformed/oversized JSON, invalid signature, non-allowlisted destination rejected |
| No-route + terminal failure | 400 does not retry; disabled route produces visible NO_ROUTE |
| Rollback + scheduled restart | Simulated delivery insert constraint failure rolls back event; restart resumes pending work and delivers it |
| Benchmark | 1,000 unique synthetic events + 100 identical duplicates; 1,000 event records, 1,000 delivery records, 1,000 receiver effects, all 1,000 delivered |

## Observed benchmark
- Unique event ingestion: **5.211 seconds** (~192 events/second).
- Ingest request latency: **p50 51 ms**, **p95 143 ms**.
- Total ingest + duplicate submission + drain: **30.697 seconds**.
- Receiver effects: **1,000**, no duplicates, all 1,000 delivery states DELIVERED.
- Local test configuration: 12 producer clients, 4 delivery workers, 100 ms poll, 600 ms HTTP timeout, 2-second lease. These are deliberately fast test settings, not production settings.

These are observed local integration-test measurements, not a commercial SLA or production load claim.

## Reproduce
With JDK 21: `./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`). The cloud image had only the runtime compiler module and not the full JDK release metadata, so verification used Maven with `-Dmaven.compiler.release= -Dmaven.compiler.source=21 -Dmaven.compiler.target=21`. Embedded PostgreSQL uses TCP only for sandbox compatibility. Tests source is in `integration-tests/src/test/java/com/eventshield/it/EventShieldIntegrationTest.java`.

The Docker Compose YAML and OpenAPI YAML were parsed successfully, and the dashboard JavaScript passed Node syntax validation. Docker Engine was not installed in the cloud verification environment; the actual Java HTTP services and real PostgreSQL database were tested independently of Docker there. A separate local Windows Docker Compose verification is recorded below.

Optional Kafka/Redis/source-history replay/public deployment are intentionally not implemented in the local MVP; no real payment, external account or private user data was used.

## Additional Windows laptop verification
- Docker Desktop Engine 29.9.2; both images built successfully with JDK 21 and Maven, PostgreSQL 16.16 started and both Flyway schemas migrated automatically.
- Host port 8080 was already occupied by another application. EventShield now uses http://127.0.0.1:18080 and the demo receiver uses http://127.0.0.1:18081. No unrelated app was stopped.
- Both health endpoints UP and dashboard HTML returned 200.
- Healthy event delivered on attempt 1. Identical duplicate returned the original event ID.
- Physically stopped the receiver container; EventShield durably accepted a synthetic event and recorded a failed attempt. Restarted receiver; automatic delivery recovered on attempt 4.
- Simulated a response timeout after receiver committed; retry succeeded on attempt 2; the receiver database recorded exactly one effect for that delivery.
- All three project containers running, database healthy. These checks were performed against the actual local Compose deployment, not just mock services.
- To reproduce: in the project folder run `pwsh -File scripts/verify-local.ps1` (PowerShell 7; local demo only). The script temporarily stops and restarts only the project's receiver, then restores its OK mode.
## Layered architecture regression verification (25 Dec 2026)
- Windows laptop: `mvnw.cmd -B clean verify` completed successfully. All four Maven reactor modules built. Real embedded PostgreSQL 14.19 and both Spring Boot HTTP services.
- **8 integration tests passed, 0 failures, 0 errors, 0 skipped** (64.23 s test suite). Verified retry, idempotency, concurrent claims, replay, security and restart recovery.
- 1,000 unique events plus 100 duplicate submissions produced exactly 1,000 receiver effects. Local benchmark: ingestion 2,794 ms, end-to-end 27,534 ms, p50 31 ms, p95 53 ms. These are local test measurements, not production throughput.
- SQL is confined to repositories; REST endpoints, migrations and Docker configuration unchanged. Docker Desktop was not running for this verification. The next START-EVENTSHIELD launch rebuilds the new source.

## Formatting-only regression verification (25 Dec 2026)
- 25 Java sources (including integration tests), dashboard HTML, JavaScript and CSS, and four Maven POMs formatted. Java and JavaScript semantic token checks passed; CSS, markup, and XML content checks passed. SQL migrations unchanged to retain Flyway checksums.
- `mvnw.cmd -B clean verify`: BUILD SUCCESS, 8 tests passed, zero failures/errors/skips (59.54 s), real PostgreSQL. 1,000 unique events plus 100 duplicates produced 1,000 receiver effects.

## Personal workspaces and UI upgrade (25 December 2026)

- Full Maven reactor BUILD SUCCESS, **9 integration tests passed, 0 failures, 0 errors, 0 skipped** (66.15 s) against real embedded PostgreSQL 14.19 and two HTTP services.
- New test verifies transaction-backed account registration, username uniqueness, BCrypt credential storage, invalid login, separate workspace keys and events, cross-workspace read/replay/destination rejection, key rotation, logout, session expiry and account persistence across restart with demo accounts disabled.
- Existing eight delivery/retry/replay/concurrency tests passed. 1,000 unique synthetic events plus 100 duplicate requests produced 1,000 receiver effects.
- Actual browser end-to-end on isolated PostgreSQL: signup, display producer key, send event, observe DELIVERED and attempt SUCCESS, sign out, sign in again and see persisted event. Responsive login layout and mock-data dashboard also visually checked, no JavaScript errors.
- V1 migration files unchanged; V2 adds accounts/session tables. Cloud Docker was unavailable, so the Maven apps and browser were run directly. The updated Windows Docker build remains to be verified after source installation. No public deployment was performed.

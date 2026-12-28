# EventShield
**Reliable webhook delivery and recovery platform** | Java 21 · Spring Boot · PostgreSQL

When a receiving service is temporarily unavailable, an event such as an order-shipped notification, account update, or payment confirmation may fail to reach its destination. EventShield safely stores accepted events before delivering them, retries temporary failures, records each attempt, and supports audited replay. A separate demo receiver demonstrates idempotent processing, so repeated delivery attempts do not repeat the business effect. EventShield is a general-purpose webhook reliability platform, not a payment processor.

## Hosted demo

[Open EventShield on Render](https://eventshield-app.onrender.com/). Create a personal workspace, then use its producer API key to send a synthetic test event and inspect delivery history. The hosted demo uses a configured receiver; failure simulation and the built-in local demo accounts are disabled there. Free hosting may take a minute or more to wake up. Use fictional data only.

The local Docker setup below also supports demonstrating receiver outages and recovery.

## Run locally (Windows or Linux/macOS)

Prerequisite: Docker Desktop (Windows/macOS) or Docker Engine with Compose (Linux). PostgreSQL does **not** need to be installed separately. No external API keys, real bank accounts, or personal database credentials are required.

On Windows, double-click **START-EVENTSHIELD.cmd** (Docker Desktop must be running). Or from the extracted project directory:
```bash
docker compose up --build -d
docker compose ps
```
Open http://127.0.0.1:18080 in your browser. The database container creates two databases on first start; Flyway runs SQL migrations for both applications automatically.

| Local demo | Value |
|---|---|
| Dashboard | http://127.0.0.1:18080 |
| Admin username/password | operator / local-admin-password |
| Viewer | viewer / local-viewer-password |
| Producer A API key | local-producer-key-a |
| Producer B API key | local-producer-key-b |
| Second tenant admin | operator-b / local-admin-b-password |
| Receiver control | receiver / local-receiver-password |
| Receiver | http://127.0.0.1:18081 |
| Health | /actuator/health on either app |

These are deliberately nonsecret **local demo** defaults. The ports bind to localhost in Compose. Never publish them as real credentials. Copy `.env.example` to `.env` and replace values for a private local installation. Changing the existing DB password requires updating PostgreSQL credentials too (not a simple env-file change). Never delete volumes to troubleshoot without backing them up.

### Try it without typing curl commands
Log in on the dashboard, enter the producer key in **Send a synthetic test event**, and send. Choose an event to see attempt details. To demonstrate recovery, run:
```bash
docker compose stop demo-receiver
# Send another event via dashboard. Inspect RETRY_WAIT.
docker compose start demo-receiver
# Refresh dashboard: it should become DELIVERED. If exhausted, replay DEAD with a reason.
```
On Windows PowerShell you can also use `scripts/demo.ps1` (after Compose starts). Linux/macOS: `bash scripts/demo.sh`. These exercise synthetic events only.

Stop safely with `docker compose down` (named volume remains). **Do not** add `-v` unless explicitly intending to erase project data.

## Personal workspaces

1. Open the dashboard and choose **Create account**.
2. Enter a workspace name, unique username and password (at least 10 characters). The application stores only a BCrypt password hash.
3. Save the unique producer API key displayed after registration. It is stored as a hash and cannot be revealed again. Use it in the dashboard test-event form or a producer HTTP client.
4. Sign out and sign back in with your username and password. Your events and routes belong to your workspace. If you forget the producer key, rotate it in Workspace Settings; the old key stops working.

The existing demo accounts remain for local testing only. Set `DEMO_ENABLED=false` in the environment to disable their authentication and producer keys (existing records remain). Restart with `docker compose up --build -d`. No database volume deletion is needed. The new V2 Flyway migration creates the account/session tables without changing the existing V1 migration.

See [Personal authentication and workspaces](docs/WORKSPACES.md) for API examples, security design and public-deployment requirements.

## Build and test without Docker
Install **JDK 21** (not merely JRE); Maven Wrapper bootstraps Maven. The integration test starts real PostgreSQL via Zonky Embedded Postgres, in a temporary private cluster and two databases. It requires a supported OS/architecture and a non-root user; no externally running DB is necessary.
```bash
bash ./mvnw clean verify
# Windows PowerShell:
.\mvnw.cmd clean verify
```
Tests use actual HTTP requests and PostgreSQL, not H2. If embedded PostgreSQL cannot run on a machine, perform tests in a Linux environment/CI. See TEST-RESULTS.md for the actual environment and measured results, including the successful local Docker deployment and receiver outage/recovery smoke test.

## Architecture
```text
 Producer --> [Spring Security + Ingest API] -- atomic TX --> [PostgreSQL]
                                                              | events
                                                              | deliveries
                                                              | attempts
                                                         scheduled worker
                                                     SKIP LOCKED + lease
                                                              |
                                                      signed HTTP POST
                                                              v
                                              [Demo Receiver + its own DB]
                                                      atomic dedup/effect
      Dashboard --> Admin API --> read history/replay --> PostgreSQL
```
The API and queue worker are modules within one service (modular monolith); the receiver is a separate Spring Boot app with a separate database. The repository uses a Maven reactor. JDBC/JdbcTemplate is deliberately used instead of JPA for explicit, race-safe SQL, and HikariCP pools connections. Flyway migrations are the schema source of truth.

### State machine and failure semantics
`PENDING -> IN_FLIGHT -> DELIVERED` or `RETRY_WAIT` or `DEAD`. A retry can re-enter IN_FLIGHT. DEAD is replayed by admins only, preserving delivery ID and attempt history. Claims atomically lock due rows, store a token and lease, then commit before network I/O. Completion checks the token; stale completions cannot override newer state. Expired leases are recovered as UNKNOWN attempts. Retries have bounded exponential delay and jitter; retryable codes include 408, 425, 429, 5xx and transport errors. No redirects.

A unique `(producer_id, external_event_id)` constraint protects ingestion. Canonical JSON sorts object keys and preserves array order; repeat identical input returns the original event; changed content returns 409. The receiver uses a unique delivery key in its database to prevent duplicate simulated effects after a lost acknowledgment. **HTTP delivery is at least once within the retry policy, never an unconditional exactly-once guarantee.** If the producer never got a 202, it must send/retry or supply a history API; the service cannot recover data it never saw.

## API examples
```bash
curl -i http://127.0.0.1:18080/api/v1/events \
 -X POST -H 'Authorization: Bearer local-producer-key-a' \
 -H 'Content-Type: application/json' \
 -d '{"eventId":"evt_001","type":"payment.succeeded","occurredAt":"2026-12-24T10:00:00Z","data":{"orderId":"ord_demo","amountMinor":49900,"currency":"INR"}}'
curl -u operator:local-admin-password http://127.0.0.1:18080/api/v1/admin/events
curl -u receiver:local-receiver-password http://127.0.0.1:18081/demo/state
curl -u receiver:local-receiver-password -X PUT -H 'Content-Type: application/json' \
 -d '{"mode":"TIMEOUT_AFTER_COMMIT"}' http://127.0.0.1:18081/demo/mode
```
See [API contract](docs/openapi.yaml) and [implementation notes](docs/architecture.md).

## Interview explanation
1. Why save before delivery? A committed acceptance is durable even if the destination is down.
2. Why unique DB constraints? Check-then-insert is not safe under concurrent requests.
3. Why row locks and leases? Parallel workers safely claim different jobs; the lease recovers crashes.
4. Why avoid HTTP inside a transaction? Network operations are slow and can block pool and locks.
5. Why not exactly-once? A response may be lost after the receiver commits, so sender cannot know; retry and idempotency are required.
6. Why not Kafka initially? PostgreSQL is already the source of truth; a single durable queue avoids infrastructure and dual-write complexity. Add transactional outbox and Kafka only for justified independent scaling.
7. How would you scale? Multiple workers using SKIP LOCKED, bounded concurrency, per-destination limits, rate limiting, metrics, broker when necessary.

## Production extensions (not implemented in this demo)
Public multi-tenant destination registration would require robust SSRF defenses, TLS, tenant/user provisioning, secret rotation, egress policy, per-destination throttling and retention. Here outbound requests are restricted to a single exact operator-configured receiver URL; personal users use expiring bearer sessions, while the explicitly enabled local demo accounts also support Basic auth. The local setup uses localhost and Docker networking. The hosted portfolio demo uses two Spring Boot services and PostgreSQL on Render. Redis, Kafka, JWT/OIDC, Prometheus/Grafana and source reconciliation are optional later phases. No real payments are processed or production traffic claimed.

Do not claim real production traffic or invented throughput on a résumé. Explain the project and practice the demo yourself.

## Layered packages
See [package structure](docs/PACKAGE-STRUCTURE.md) for the current source layout and study order. Controllers call services; SQL lives in repositories.

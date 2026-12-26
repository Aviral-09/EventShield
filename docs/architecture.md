# Implementation notes

## Service boundaries and code map
- `IngestController`: size limit and HTTP responses. `IngestService`: parse, canonicalize, authenticate via filter, hash, conflict-safe insert and transactionally derive delivery rows.
- `DeliveryStore`: PostgreSQL claim, lease recovery, completion using fencing token, atomic attempt history. `DeliveryWorker`: bounded executor and HTTP request with deadline. `RetryPolicy`: classification and exponential jittered backoff.
- `AdminController`: owner-scoped reads, role-restricted replay, destination management, summary counts and audit.
- `ReceiverController`: signature validation and controllable failure demo; `EffectService`: effect ledger unique key and local transaction.
- `ShieldConfig`: limits, credentials and environment-configurable URL. `DemoSetup`: seeds two tenants and one fixed receiver route for tenant A.
- `db/migration/V1__init.sql`: primary schema. `db/receiver/V1__receiver.sql`: separate receiver schema. `integration-tests`: real PostgreSQL and HTTP test suite.

## Ingress transaction
1. Validate JSON (max 64 KiB, required fields, IDs, timestamp), authenticate API key by SHA-256 hash.
2. Read enabled matching routes, insert event using PostgreSQL ON CONFLICT DO NOTHING.
3. If ID already exists, compare canonical JSON hash and return the existing ID (or 409). If new, insert delivery row for each route in same transaction. No response 202 unless commit succeeded. Zero routes is visible as NO_ROUTE.

## Queue transaction
Claim due PENDING/RETRY_WAIT rows with FOR UPDATE OF d SKIP LOCKED. Write IN_FLIGHT, token, lease expiry and STARTED attempt in a transaction. Commit and send outside it. Finish conditional on current token, using one transaction for state and attempt update. On lease expiry recover expired rows in a small bounded batch, record UNKNOWN, schedule retry or DEAD depending on budget. A lease is not a remote lock; duplicates remain possible and receiver idempotency is mandatory. If network response is 2xx, mark delivery DELIVERED; 4xx usually terminal. The receiver's unique key insertion is the fictional one-time business effect (a ledger row).

## Schema
`producers 1 -> N events 1 -> N deliveries N -> 1 destinations`; attempts are 1:N under a delivery. Audit records relate actions to targets. Receiver database holds its own effect ledger. FK and uniqueness constraints encode invariants. Due and lease indexes support polling; event indexes support paginated admin views.

## Local security assumptions
Separate high entropy producer keys hashed at rest, BCrypt-backed workspace accounts, hashed expiring bearer sessions, demo-only Basic admin roles, owner-scoped access, HMAC with timestamp and constant-time validation, capped bodies, exact administrator-configured destination allowlist, no HTTP redirects, no user-controlled outbound target. Demo seed secrets are intentionally public placeholders for localhost only. Never expose local ports outside localhost. A public service needs TLS, robust credential provisioning/rotation, CSRF/origin handling for browser sessions, stronger egress/DNS controls and infrastructure monitoring.

## Observability
Actuator readiness/liveness, metrics counters for accepted and duplicate events plus attempts by outcome; admin API summary status counts and oldest due age. Structured log fields identify delivery, attempt and result without logging payload or secret. Production metrics persistence and alerts are future scope.

## Layered packages
See [package structure](PACKAGE-STRUCTURE.md) for the current source layout and study order. Controllers call services; SQL lives in repositories.

## Personal workspaces
See [WORKSPACES.md](WORKSPACES.md). V2 credentials and sessions extend the existing producers-as-workspaces model, and all AdminService operations derive the database owner from the authenticated account.

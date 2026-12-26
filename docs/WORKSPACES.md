# Personal authentication and workspace isolation

## What changed

EventShield's original `producers` table doubles as the workspace table. This keeps the design simple and reuses the existing producer ownership columns. Each newly registered user creates exactly one independent workspace with an administrator account, a unique secret API key and a preconfigured demo receiver. Each workspace keeps its own events, destinations, deliveries and audit trail.

### Code map

- `controller/AuthController.java`: registration, login, current profile, logout, producer key rotation.
- `service/AccountService.java`: validation, BCrypt password hashing, transactional workspace/account creation, random session tokens and API key generation.
- `repository/AccountRepository.java`: account lookup, hashed session storage/expiry and revocation.
- `repository/ProducerRepository.java`: producer/workspace key hashing and updates.
- `config/SecurityConfig.java`: bearer credential authentication, access roles, and demo-only legacy Basic auth.
- `service/AdminService.java`: resolves workspace ownership from the authenticated account. Requests cannot choose a tenant ID.
- `db/migration/V2__accounts.sql`: new accounts and session tables; existing V1 and delivery data unchanged.
- `static/index.html`, `style.css`, `app.js`: registration/login, workspace selection by account, responsive dashboard, test events, route controls, API key and logout.

## API flow

Use local HTTP only for the demo. Use HTTPS in a real deployment.

| API | Purpose | Credential |
|---|---|---|
| POST /api/v1/auth/register | Create a workspace and receive a session + one-time producer key | None |
| POST /api/v1/auth/login | Return a new expiring session | Username/password JSON |
| GET /api/v1/auth/me | Current user/workspace | Bearer session token |
| POST /api/v1/auth/logout | Revoke current session | Bearer session token |
| POST /api/v1/auth/producer-key | Generate new producer key, revokes old key | Admin session token |
| POST /api/v1/events | Accept an event | Producer key (not a session token) |
| /api/v1/admin/... | List, inspect, replay and manage routes within workspace | Session token; legacy Basic for demo users only |

Example registration JSON (synthetic sample):
```json
{"username":"example-user","password":"choose-a-long-unique-password","workspaceName":"Example workspace"}
```

Registration creates the workspace, account, one default demo route and an authenticated session in a single transaction. Duplicate username requests fail with 409 and cannot leave orphaned workspaces. The session is random 256-bit material, kept in the browser's memory only, SHA-256-hashed at rest, valid for eight hours and revoked on logout. Reloading the page requires a new sign-in. API keys are random 256-bit secrets, stored hashed and revealed only at creation/rotation. Passwords use BCrypt, never plain text.

## Tenant isolation

A user account belongs to one producer/workspace. Admin APIs derive ownership from authenticated identity, never from user-provided tenant parameters. A producer API key grants event creation only; a session token grants dashboard operations only. An account may not read or replay another workspace's deliveries, or modify its destinations. The database retains credentials and accounts across restarts.

## Deployment boundary

This is a working personal-workspace portfolio edition, not a public production service yet. The demo accounts and demo receiver are for local development. Before public hosting:

- Disable demo accounts and keys with `DEMO_ENABLED=false`, replace database and receiver signing secrets, and ensure demo-receiver management endpoints stay internal.
- Use HTTPS, reverse proxy request-size limits, authentication and registration rate limiting, and an appropriate secret manager. Restrict database network access and enable backups.
- Add account recovery/verification and abuse controls if enabling public signup. Establish retention and session lifecycle policies.
- Keep destination URLs operator-allowlisted until safe customer-managed destinations are implemented, with DNS/IP egress restrictions and per-workspace signing key rotation. This app intentionally supports only the configured demo receiver; arbitrary external URL registration is not enabled.
- Test real deployment, isolation, scaling, and security before accepting third-party production traffic.

No real payments or external webhooks are involved in this demo. Deployment itself is not included in this update.

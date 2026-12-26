# EventShield package structure

The existing REST API, PostgreSQL schema, retry behavior, Docker setup and dashboard are unchanged. The source is split into simple responsibility-based packages.

```text
eventshield-service/src/main/java/com/eventshield/
  EventShieldApplication.java
  controller/      IngestController, AdminController, AuthController
  service/         IngestService, AdminService, RetryPolicy, AccountService
  repository/      EventRepository, AdminRepository, ProducerRepository, DeliveryStore, AccountRepository
  dto/             IngestResult, DestinationRoute, ExistingEvent, DeliveryJob, WorkspaceAccount, WorkspaceProfile, AuthGrant, RegisterRequest, LoginRequest
  config/          ShieldConfig, SecurityConfig, DemoSetup
  worker/          DeliveryWorker
  util/            Crypto

demo-receiver/src/main/java/com/eventreceiver/
  ReceiverApplication.java
  controller/      ReceiverController
  service/         EffectService
  repository/      EffectRepository
  config/          ReceiverSecurity
```

## Read the project in this order
1. IngestController receives an HTTP request; IngestService validates it and opens one transaction.
2. EventRepository inserts the event and its delivery records. PostgreSQL constraints prevent duplicates.
3. DeliveryWorker polls DeliveryStore, which implements atomic queue claims and writes attempt history.
4. RetryPolicy decides which responses to retry and calculates the next delay.
5. ReceiverController verifies the signature; EffectService uses EffectRepository to record one business effect.
6. AdminController calls AdminService, which validates access and replay rules; AdminRepository executes SQL.
7. The dashboard in src/main/resources/static calls the unchanged REST endpoints.

DTOs carry data between layers. Configuration sets up security, properties and initial demo records. JdbcTemplate is used instead of JPA because this project's queue uses explicit PostgreSQL locking and atomic SQL. Spring MVC powers the REST controllers; no server-rendered views are required. Controllers have no direct database access. DeliveryStore is a specialized transactional queue repository, not an additional generic CRUD abstraction.

The integration-tests module remains independent and tests the same behavior. Do not claim to have implemented or tested features that are not present.

Personal auth flow: AuthController → AccountService → AccountRepository / ProducerRepository → PostgreSQL. The SecurityConfig bearer filter resolves the hashed session token to the current workspace. AdminService uses that workspace ID for all reads and modifications.

CREATE TABLE producers (
 id uuid PRIMARY KEY, name text NOT NULL, api_key_hash char(64) NOT NULL UNIQUE,
 enabled boolean NOT NULL DEFAULT true, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE destinations (
 id uuid PRIMARY KEY, producer_id uuid NOT NULL REFERENCES producers(id), name text NOT NULL,
 url text NOT NULL, event_type_filter text NOT NULL DEFAULT '*', enabled boolean NOT NULL DEFAULT true,
 signing_key_ref text NOT NULL DEFAULT 'demo-v1', version integer NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE events (
 id uuid PRIMARY KEY, producer_id uuid NOT NULL REFERENCES producers(id),
 external_event_id varchar(128) NOT NULL, event_type varchar(128) NOT NULL,
 payload jsonb NOT NULL, payload_sha256 char(64) NOT NULL,
 received_at timestamptz NOT NULL DEFAULT now(), route_count integer NOT NULL CHECK(route_count >= 0),
 UNIQUE(producer_id, external_event_id));
CREATE TABLE deliveries (
 id uuid PRIMARY KEY, event_id uuid NOT NULL REFERENCES events(id),
 destination_id uuid NOT NULL REFERENCES destinations(id), target_url_snapshot text NOT NULL,
 key_ref_snapshot text NOT NULL, status varchar(16) NOT NULL CHECK(status IN ('PENDING','IN_FLIGHT','RETRY_WAIT','DELIVERED','DEAD')),
 attempts_total integer NOT NULL DEFAULT 0 CHECK(attempts_total >= 0),
 attempts_in_cycle integer NOT NULL DEFAULT 0 CHECK(attempts_in_cycle >= 0),
 replay_count integer NOT NULL DEFAULT 0 CHECK(replay_count >= 0),
 next_attempt_at timestamptz NOT NULL DEFAULT now(), lease_until timestamptz, claim_token uuid,
 created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
 delivered_at timestamptz, last_error varchar(128), UNIQUE(event_id,destination_id),
 CHECK ((status='IN_FLIGHT') = (claim_token IS NOT NULL AND lease_until IS NOT NULL)));
CREATE TABLE delivery_attempts (
 id uuid PRIMARY KEY, delivery_id uuid NOT NULL REFERENCES deliveries(id), attempt_no integer NOT NULL,
 started_at timestamptz NOT NULL DEFAULT now(), finished_at timestamptz,
 outcome varchar(16) NOT NULL CHECK(outcome IN ('STARTED','SUCCESS','RETRY','TERMINAL','UNKNOWN')),
 http_status integer, latency_ms bigint, error_code varchar(128), UNIQUE(delivery_id,attempt_no));
CREATE TABLE audit_log (
 id uuid PRIMARY KEY, actor_id text NOT NULL, action text NOT NULL, target_id uuid NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(), reason varchar(500), metadata jsonb NOT NULL DEFAULT '{}'::jsonb);
CREATE INDEX delivery_due_idx ON deliveries(next_attempt_at,id) WHERE status IN ('PENDING','RETRY_WAIT');
CREATE INDEX delivery_lease_idx ON deliveries(lease_until) WHERE status='IN_FLIGHT';
CREATE INDEX events_producer_time_idx ON events(producer_id,received_at DESC,id DESC);
CREATE INDEX destinations_producer_idx ON destinations(producer_id);

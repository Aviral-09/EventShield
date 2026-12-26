CREATE TABLE receiver_effects (
 delivery_key uuid PRIMARY KEY, event_id uuid NOT NULL, payload_hash char(64) NOT NULL,
 applied_at timestamptz NOT NULL DEFAULT now()
);

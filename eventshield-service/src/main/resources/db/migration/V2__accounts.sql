-- Each producer is also a workspace. Existing event data stays intact.
CREATE TABLE accounts (
    username varchar(40) PRIMARY KEY,
    password_hash varchar(100) NOT NULL,
    producer_id uuid NOT NULL REFERENCES producers(id),
    role varchar(12) NOT NULL CHECK (role IN ('ADMIN', 'VIEWER')),
    demo boolean NOT NULL DEFAULT false,
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE account_sessions (
    token_hash char(64) PRIMARY KEY,
    username varchar(40) NOT NULL REFERENCES accounts(username) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX account_sessions_expiry_idx ON account_sessions(expires_at);
CREATE INDEX accounts_workspace_idx ON accounts(producer_id);

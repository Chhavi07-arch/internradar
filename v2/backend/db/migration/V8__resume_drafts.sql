CREATE TABLE app.resume_facts (
    account_id uuid PRIMARY KEY REFERENCES app.accounts(id) ON DELETE CASCADE,
    document jsonb NOT NULL CHECK (jsonb_typeof(document) = 'object'),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE app.resume_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id uuid NOT NULL REFERENCES app.accounts(id) ON DELETE CASCADE,
    listing_id uuid NOT NULL REFERENCES catalogue.listings(id),
    listing_title text NOT NULL,
    listing_company text NOT NULL,
    listing_url text NOT NULL,
    digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
    content bytea NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 200000),
    facts_snapshot jsonb NOT NULL CHECK (jsonb_typeof(facts_snapshot) = 'object'),
    evidence_snapshot jsonb NOT NULL CHECK (jsonb_typeof(evidence_snapshot) = 'array'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (account_id, digest)
);

CREATE INDEX resume_versions_account_history_idx ON app.resume_versions (account_id, created_at DESC, id DESC);
CREATE INDEX resume_versions_listing_idx ON app.resume_versions (listing_id);

GRANT SELECT, INSERT, UPDATE ON app.resume_facts TO internradar_web;
-- The application can append and read, but cannot edit or remove approved versions.
GRANT SELECT, INSERT ON app.resume_versions TO internradar_web;

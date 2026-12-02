CREATE TABLE app.studio_drafts (
    account_id uuid NOT NULL REFERENCES app.accounts(id) ON DELETE CASCADE,
    listing_id uuid NOT NULL REFERENCES catalogue.listings(id) ON DELETE CASCADE,
    lines jsonb NOT NULL CHECK (jsonb_typeof(lines) = 'array'),
    digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, listing_id)
);

CREATE INDEX studio_drafts_listing_idx ON app.studio_drafts (listing_id);

-- Keep approved exports even when the shared catalogue drops a listing.
CREATE TABLE app.studio_snapshots (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id uuid NOT NULL REFERENCES app.accounts(id) ON DELETE CASCADE,
    listing_id uuid NOT NULL,
    listing_title text NOT NULL,
    listing_company text NOT NULL,
    digest text NOT NULL CHECK (digest ~ '^[0-9a-f]{64}$'),
    lines jsonb NOT NULL CHECK (jsonb_typeof(lines) = 'array'),
    provenance jsonb NOT NULL CHECK (jsonb_typeof(provenance) = 'object'),
    pdf bytea NOT NULL CHECK (octet_length(pdf) > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (account_id, listing_id, digest)
);

CREATE INDEX studio_snapshots_job_history_idx ON app.studio_snapshots (account_id, listing_id, created_at DESC, id DESC);
CREATE INDEX studio_snapshots_history_idx ON app.studio_snapshots (account_id, created_at DESC, id DESC);

GRANT SELECT, INSERT, UPDATE ON app.studio_drafts TO internradar_web;
GRANT SELECT, INSERT ON app.studio_snapshots TO internradar_web;

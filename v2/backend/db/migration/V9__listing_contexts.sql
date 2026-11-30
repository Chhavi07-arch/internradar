CREATE TABLE app.listing_contexts (
    account_id uuid NOT NULL REFERENCES app.accounts(id) ON DELETE CASCADE,
    listing_id uuid NOT NULL REFERENCES catalogue.listings(id) ON DELETE CASCADE,
    document jsonb NOT NULL CHECK (jsonb_typeof(document) = 'object'),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, listing_id)
);

CREATE INDEX listing_contexts_listing_idx ON app.listing_contexts (listing_id);

GRANT SELECT, INSERT, UPDATE ON app.listing_contexts TO internradar_web;

-- Historical sightings have no recorded compensation evidence.
ALTER TABLE catalogue.sightings ADD COLUMN compensation jsonb NOT NULL DEFAULT '[]'::jsonb
    CHECK (jsonb_typeof(compensation) = 'array'
        AND NOT jsonb_path_exists(compensation, 'strict $[*] ? (@.type() != "string")', silent => true));

CREATE OR REPLACE VIEW catalogue.listing_evidence AS
SELECT v.listing_id, s.kind, s.board_slug, v.external_id, v.source_url, v.last_seen_at,
    v.consecutive_misses < 2 AS observed_active, v.compensation
FROM catalogue.sightings v JOIN catalogue.sources s ON s.id = v.source_id
WHERE s.category = 'company_board';

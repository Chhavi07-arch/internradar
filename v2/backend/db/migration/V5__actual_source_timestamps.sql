-- Historical scheduled windows are retained; unknown completion times stay NULL.
ALTER TABLE catalogue.sources ADD COLUMN last_successful_at timestamptz;
ALTER TABLE schedule.tasks ADD COLUMN last_attempt_at timestamptz, ADD COLUMN completed_at timestamptz;

CREATE OR REPLACE VIEW catalogue.source_status AS
SELECT s.id, s.source_key, s.kind, s.category, s.origin, s.enabled, s.endpoint_url, s.board_slug,
    COALESCE(s.display_name, c.name, s.source_key) AS name, c.name AS company, c.website_url AS company_url,
    s.last_successful_window,
    t.state AS last_state, t.error_code AS last_error, t.attempt AS last_attempt,
    t.window_start AS last_window, t.next_run_at,
    (SELECT count(*) FROM catalogue.sightings v JOIN catalogue.listings l ON l.id = v.listing_id
        WHERE v.source_id = s.id AND l.active AND v.consecutive_misses < 2) AS active_listings,
    (SELECT count(*) FROM catalogue.sightings v JOIN catalogue.listings l ON l.id = v.listing_id
        WHERE v.source_id = s.id AND l.active AND v.consecutive_misses < 2
          AND l.title ~* '\m(interns?|internships?|trainees?|apprentices?|apprenticeships?)\M') AS internship_listings,
    (SELECT count(*) FROM catalogue.funding_mentions m WHERE m.feed_source_id = s.id) AS funding_mentions,
    s.last_successful_at, t.last_attempt_at, t.completed_at
FROM catalogue.sources s
LEFT JOIN catalogue.companies c ON c.id = s.company_id
LEFT JOIN LATERAL (
    SELECT state, error_code, attempt, window_start, next_run_at, last_attempt_at, completed_at FROM schedule.tasks
    WHERE source_id = s.id ORDER BY window_start DESC LIMIT 1
) t ON true;

-- Public sightings only; the web role still cannot read the underlying source or task tables.
CREATE VIEW catalogue.listing_evidence AS
SELECT v.listing_id, s.kind, s.board_slug, v.external_id, v.source_url, v.last_seen_at,
    v.consecutive_misses < 2 AS observed_active
FROM catalogue.sightings v JOIN catalogue.sources s ON s.id = v.source_id
WHERE s.category = 'company_board';
GRANT SELECT ON catalogue.listing_evidence TO internradar_web;

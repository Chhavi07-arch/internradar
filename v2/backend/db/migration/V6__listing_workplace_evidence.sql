-- No inference for historical rows; metadata is populated by successful snapshots.
ALTER TABLE catalogue.listings ADD COLUMN internship_hint boolean, ADD COLUMN remote_hint boolean;
GRANT UPDATE (internship_hint, remote_hint) ON catalogue.listings TO internradar_research;

ALTER TABLE catalogue.listings ADD COLUMN closes_on date;
GRANT UPDATE (closes_on) ON catalogue.listings TO internradar_research;

ALTER TABLE catalogue.funding_events ADD COLUMN board_check_status text
    CHECK (board_check_status IN ('no_board_found', 'check_failed', 'board_verified'));

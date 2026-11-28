-- Additive: classify sources, add Lever/Ashby boards, funding intelligence, a platform
-- registry, and a public source-health view. No existing rows or columns are removed.

ALTER TABLE catalogue.sources
    ADD COLUMN category text NOT NULL DEFAULT 'company_board'
        CHECK (category IN ('company_board', 'funding_feed', 'funding_verifier')),
    ADD COLUMN display_name text,
    ADD COLUMN origin text NOT NULL DEFAULT 'watchlist'
        CHECK (origin IN ('watchlist', 'funding_radar', 'system'));

-- Public Ashby and Lever boards from the legacy watchlist, rechecked on 2026-11-29.
WITH boards (slug, name, website_url, kind, board_slug, endpoint_url) AS (
    VALUES
        ('sarvam-ai', 'Sarvam AI', 'https://www.sarvam.ai', 'ashby', 'sarvam', 'https://api.ashbyhq.com/posting-api/job-board/sarvam'),
        ('ema', 'Ema', 'https://www.ema.co', 'ashby', 'ema', 'https://api.ashbyhq.com/posting-api/job-board/ema'),
        ('lyzr', 'Lyzr', 'https://www.lyzr.ai', 'ashby', 'lyzr', 'https://api.ashbyhq.com/posting-api/job-board/lyzr'),
        ('smallest-ai', 'Smallest AI', 'https://smallest.ai', 'ashby', 'smallest', 'https://api.ashbyhq.com/posting-api/job-board/smallest'),
        ('reo-dev', 'Reo.Dev', 'https://www.reo.dev', 'ashby', 'reo-dev', 'https://api.ashbyhq.com/posting-api/job-board/reo-dev'),
        ('clueso', 'Clueso', 'https://www.clueso.io', 'ashby', 'clueso', 'https://api.ashbyhq.com/posting-api/job-board/clueso'),
        ('bolna', 'Bolna', 'https://www.bolna.ai', 'ashby', 'bolna', 'https://api.ashbyhq.com/posting-api/job-board/bolna'),
        ('spotdraft', 'SpotDraft', 'https://www.spotdraft.com', 'ashby', 'spotdraft', 'https://api.ashbyhq.com/posting-api/job-board/spotdraft'),
        ('composio', 'Composio', 'https://composio.dev', 'ashby', 'composio', 'https://api.ashbyhq.com/posting-api/job-board/composio'),
        ('atlan', 'Atlan', 'https://atlan.com', 'ashby', 'atlan', 'https://api.ashbyhq.com/posting-api/job-board/atlan'),
        ('signoz', 'SigNoz', 'https://signoz.io', 'ashby', 'signoz', 'https://api.ashbyhq.com/posting-api/job-board/signoz'),
        ('elevenlabs', 'ElevenLabs', 'https://elevenlabs.io', 'ashby', 'elevenlabs', 'https://api.ashbyhq.com/posting-api/job-board/elevenlabs'),
        ('openai', 'OpenAI', 'https://openai.com', 'ashby', 'openai', 'https://api.ashbyhq.com/posting-api/job-board/openai'),
        ('cred', 'CRED', 'https://cred.club', 'lever', 'cred', 'https://api.lever.co/v0/postings/cred?mode=json'),
        ('meesho', 'Meesho', 'https://www.meesho.com', 'lever', 'meesho', 'https://api.lever.co/v0/postings/meesho?mode=json'),
        ('fampay', 'FamPay', 'https://famapp.in', 'lever', 'fampay', 'https://api.lever.co/v0/postings/fampay?mode=json'),
        ('zeta', 'Zeta', 'https://www.zeta.tech', 'lever', 'zeta', 'https://api.lever.co/v0/postings/zeta?mode=json'),
        ('mindtickle', 'Mindtickle', 'https://www.mindtickle.com', 'lever', 'mindtickle', 'https://api.lever.co/v0/postings/mindtickle?mode=json')
), companies AS (
    INSERT INTO catalogue.companies (slug, name, website_url)
    SELECT slug, name, website_url FROM boards
    ON CONFLICT (slug) DO UPDATE SET name = excluded.name
    RETURNING id, slug
)
INSERT INTO catalogue.sources (source_key, kind, endpoint_url, board_slug, company_id)
SELECT b.kind || ':' || b.board_slug, b.kind, b.endpoint_url, b.board_slug, c.id
FROM boards b JOIN companies c ON c.slug = b.slug
ON CONFLICT (source_key) DO NOTHING;

-- Public startup-news RSS feeds used for funding announcements, plus the careers-board verifier.
INSERT INTO catalogue.sources (source_key, kind, endpoint_url, category, display_name, origin)
VALUES
    ('funding_feed:entrackr', 'funding_feed', 'https://entrackr.com/rss', 'funding_feed', 'Entrackr', 'system'),
    ('funding_feed:inc42', 'funding_feed', 'https://inc42.com/feed/', 'funding_feed', 'Inc42', 'system'),
    ('funding_feed:yourstory', 'funding_feed', 'https://yourstory.com/category/funding/feed', 'funding_feed', 'YourStory Funding', 'system'),
    ('funding_feed:indianstartupnews', 'funding_feed', 'https://indianstartupnews.com/rss', 'funding_feed', 'Indian Startup News', 'system'),
    ('funding_boards:verifier', 'funding_boards', 'internal://funding-board-verification', 'funding_verifier',
        'Careers-board verification', 'system')
ON CONFLICT (source_key) DO NOTHING;

CREATE TABLE catalogue.funding_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    company text NOT NULL CHECK (btrim(company) <> ''),
    company_norm text NOT NULL CHECK (btrim(company_norm) <> ''),
    round text,
    amount_text text,
    -- Approximate; INR amounts are converted at a fixed documented rate.
    amount_usd numeric(16, 0) CHECK (amount_usd IS NULL OR amount_usd >= 0),
    lead_investors text,
    sectors text[] NOT NULL DEFAULT '{}',
    is_tech boolean NOT NULL DEFAULT false,
    headline text NOT NULL CHECK (btrim(headline) <> ''),
    article_url text NOT NULL CHECK (article_url ~ '^https?://'),
    published_at timestamptz NOT NULL,
    discovered_at timestamptz NOT NULL DEFAULT now(),
    board_kind text CHECK (board_kind IN ('greenhouse', 'lever', 'ashby')),
    board_slug text CHECK (board_slug ~ '^[a-z0-9][a-z0-9_-]{0,127}$'),
    board_checked_at timestamptz,
    company_id uuid REFERENCES catalogue.companies(id),
    source_id uuid REFERENCES catalogue.sources(id)
);
CREATE INDEX funding_events_company_idx ON catalogue.funding_events (company_norm, published_at);
CREATE INDEX funding_events_recent_idx ON catalogue.funding_events (published_at DESC, id);

CREATE TABLE catalogue.funding_mentions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id uuid NOT NULL REFERENCES catalogue.funding_events(id),
    feed_source_id uuid REFERENCES catalogue.sources(id),
    article_url text NOT NULL UNIQUE CHECK (article_url ~ '^https?://'),
    headline text NOT NULL CHECK (btrim(headline) <> ''),
    published_at timestamptz,
    discovered_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX funding_mentions_event_idx ON catalogue.funding_mentions (event_id);
CREATE INDEX funding_mentions_feed_idx ON catalogue.funding_mentions (feed_source_id);

-- Where opportunities could come from, and whether InternRadar is permitted and able to use them.
CREATE TABLE catalogue.platforms (
    slug text PRIMARY KEY CHECK (slug ~ '^[a-z0-9][a-z0-9-]{0,63}$'),
    name text NOT NULL,
    category text NOT NULL
        CHECK (category IN ('job_platform', 'startup_platform', 'ats_provider', 'company_careers', 'funding_intelligence')),
    website_url text NOT NULL CHECK (website_url ~ '^https://'),
    integration text NOT NULL,
    status text NOT NULL CHECK (status IN ('active', 'planned', 'unsupported')),
    source_kind text,
    note text NOT NULL,
    sort_order integer NOT NULL DEFAULT 100
);

INSERT INTO catalogue.platforms (slug, name, category, website_url, integration, status, source_kind, note, sort_order) VALUES
    ('greenhouse', 'Greenhouse job boards', 'ats_provider', 'https://www.greenhouse.com', 'Public Job Board API', 'active', 'greenhouse',
        'Documented public API for each company''s job board. Polled every 30 minutes.', 10),
    ('lever', 'Lever job boards', 'ats_provider', 'https://www.lever.co', 'Public Postings API', 'active', 'lever',
        'Documented public postings API for each company. Polled every 30 minutes.', 11),
    ('ashby', 'Ashby job boards', 'ats_provider', 'https://www.ashbyhq.com', 'Public Job Posting API', 'active', 'ashby',
        'Documented public posting API; includes employment type and published compensation. Polled every 30 minutes.', 12),
    ('smartrecruiters', 'SmartRecruiters', 'ats_provider', 'https://www.smartrecruiters.com', 'Public Posting API', 'planned', NULL,
        'Public posting API exists; needs a verified list of relevant companies before enabling.', 20),
    ('workable', 'Workable', 'ats_provider', 'https://www.workable.com', 'Public job board endpoint', 'planned', NULL,
        'Per-company public job boards; needs a verified list of relevant companies before enabling.', 21),
    ('workday', 'Workday career sites', 'ats_provider', 'https://www.workday.com', 'None', 'unsupported', NULL,
        'No documented public jobs API. Not integrated.', 22),
    ('company-careers', 'Company careers pages', 'company_careers', 'https://github.com/Chhavi07-arch/internradar', 'Via ATS APIs', 'active', NULL,
        'Company boards are read through their Greenhouse, Lever or Ashby APIs, never by scraping HTML pages.', 30),
    ('entrackr', 'Entrackr', 'funding_intelligence', 'https://entrackr.com', 'Public RSS feed', 'active', 'funding_feed',
        'Funding headlines from the public feed; each event links to its article.', 40),
    ('inc42', 'Inc42', 'funding_intelligence', 'https://inc42.com', 'Public RSS feed', 'active', 'funding_feed',
        'Funding headlines from the public feed; each event links to its article.', 41),
    ('yourstory', 'YourStory', 'funding_intelligence', 'https://yourstory.com', 'Public RSS feed', 'active', 'funding_feed',
        'Funding category feed; each event links to its article.', 42),
    ('indianstartupnews', 'Indian Startup News', 'funding_intelligence', 'https://indianstartupnews.com', 'Public RSS feed', 'active', 'funding_feed',
        'Funding headlines from the public feed; each event links to its article.', 43),
    ('linkedin', 'LinkedIn Jobs', 'job_platform', 'https://www.linkedin.com/jobs', 'None', 'unsupported', NULL,
        'No public job-search API for this use, and LinkedIn''s terms prohibit automated collection. Not integrated.', 60),
    ('naukri', 'Naukri.com', 'job_platform', 'https://www.naukri.com', 'None', 'unsupported', NULL,
        'No public job-search API, and its terms prohibit automated access. Not integrated.', 61),
    ('indeed', 'Indeed', 'job_platform', 'https://www.indeed.com', 'None', 'unsupported', NULL,
        'Public job-search API is no longer offered, and its terms prohibit scraping. Not integrated.', 62),
    ('glassdoor', 'Glassdoor', 'job_platform', 'https://www.glassdoor.com', 'None', 'unsupported', NULL,
        'Public API is no longer offered, and its terms prohibit scraping. Not integrated.', 63),
    ('internshala', 'Internshala', 'job_platform', 'https://internshala.com', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 64),
    ('foundit', 'Foundit', 'job_platform', 'https://www.foundit.in', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 65),
    ('cutshort', 'Cutshort', 'job_platform', 'https://cutshort.io', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 66),
    ('hirist', 'Hirist', 'job_platform', 'https://www.hirist.tech', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 67),
    ('instahyre', 'Instahyre', 'job_platform', 'https://www.instahyre.com', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 68),
    ('iimjobs', 'iimjobs', 'job_platform', 'https://www.iimjobs.com', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 69),
    ('shine', 'Shine.com', 'job_platform', 'https://www.shine.com', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 70),
    ('timesjobs', 'TimesJobs', 'job_platform', 'https://www.timesjobs.com', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 71),
    ('freshersworld', 'Freshersworld', 'job_platform', 'https://www.freshersworld.com', 'None', 'unsupported', NULL,
        'No official public listings API found. Would need a partnership or permitted feed.', 72),
    ('wellfound', 'Wellfound', 'startup_platform', 'https://wellfound.com', 'None', 'unsupported', NULL,
        'No official public jobs API found; many listed startups use Greenhouse, Lever or Ashby, which are covered directly.', 80),
    ('yc-work-at-a-startup', 'Y Combinator Work at a Startup', 'startup_platform', 'https://www.workatastartup.com', 'None', 'unsupported', NULL,
        'No official public jobs API found. YC companies on Greenhouse, Lever or Ashby can be added directly.', 81),
    ('welcome-to-the-jungle', 'Welcome to the Jungle', 'startup_platform', 'https://www.welcometothejungle.com', 'None', 'unsupported', NULL,
        'No official public jobs API found. Not integrated.', 82);

CREATE INDEX listings_closes_at_idx ON catalogue.listings (closes_at) WHERE active AND closes_at IS NOT NULL;

-- Public health per source from the latest scheduled task. Runs with the owner's rights, so the
-- web role can read health without access to schedule.* or to any private data.
CREATE VIEW catalogue.source_status AS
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
    (SELECT count(*) FROM catalogue.funding_mentions m WHERE m.feed_source_id = s.id) AS funding_mentions
FROM catalogue.sources s
LEFT JOIN catalogue.companies c ON c.id = s.company_id
LEFT JOIN LATERAL (
    SELECT state, error_code, attempt, window_start, next_run_at FROM schedule.tasks
    WHERE source_id = s.id ORDER BY window_start DESC LIMIT 1
) t ON true;

GRANT SELECT ON catalogue.funding_events, catalogue.funding_mentions, catalogue.platforms,
    catalogue.source_status TO internradar_web;
GRANT SELECT, INSERT, UPDATE ON catalogue.funding_events, catalogue.funding_mentions TO internradar_research;
GRANT SELECT ON catalogue.platforms TO internradar_research;

-- Provenance per listing (which kinds of public source have seen it), readable by the web role.
CREATE VIEW catalogue.listing_sources AS
SELECT v.listing_id, s.kind, s.board_slug, max(v.last_seen_at) AS last_seen_at
FROM catalogue.sightings v JOIN catalogue.sources s ON s.id = v.source_id
WHERE s.category = 'company_board'
GROUP BY v.listing_id, s.kind, s.board_slug;

GRANT SELECT ON catalogue.listing_sources TO internradar_web;

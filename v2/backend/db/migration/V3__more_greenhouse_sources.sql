-- Public Greenhouse boards from the legacy watchlist, rechecked on 2026-11-28.
WITH boards (slug, name, website_url, board_slug) AS (
    VALUES
        ('anthropic', 'Anthropic', 'https://www.anthropic.com', 'anthropic'),
        ('cloudsek', 'CloudSEK', 'https://www.cloudsek.com', 'cloudsek'),
        ('databricks', 'Databricks', 'https://www.databricks.com', 'databricks'),
        ('druva', 'Druva', 'https://www.druva.com', 'druva'),
        ('glean', 'Glean', 'https://www.glean.com', 'gleanwork'),
        ('groww', 'Groww', 'https://groww.in', 'groww'),
        ('hackerrank', 'HackerRank', 'https://www.hackerrank.com', 'hackerrank'),
        ('inmobi', 'InMobi', 'https://www.inmobi.com', 'inmobi'),
        ('observe-ai', 'Observe.AI', 'https://www.observe.ai', 'observeai'),
        ('razorpay', 'Razorpay', 'https://razorpay.com', 'razorpaysoftwareprivatelimited'),
        ('rubrik', 'Rubrik', 'https://www.rubrik.com', 'rubrik'),
        ('truefoundry', 'TrueFoundry', 'https://www.truefoundry.com', 'truefoundry')
), companies AS (
    INSERT INTO catalogue.companies (slug, name, website_url)
    SELECT slug, name, website_url FROM boards
    ON CONFLICT (slug) DO UPDATE SET name = excluded.name
    RETURNING id, slug
)
INSERT INTO catalogue.sources (source_key, kind, endpoint_url, board_slug, company_id)
SELECT 'greenhouse:' || b.board_slug, 'greenhouse',
    'https://boards-api.greenhouse.io/v1/boards/' || b.board_slug || '/jobs', b.board_slug, c.id
FROM boards b JOIN companies c ON c.slug = b.slug
ON CONFLICT (source_key) DO NOTHING;

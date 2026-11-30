package dev.internradar.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only views of public catalogue data: funding news with hiring signals, source health, and profile
 * autocomplete. Nothing here reads or returns any student's private data; the session is checked only to require
 * a verified sign-in.
 */
@RestController
@RequestMapping("/api")
class InsightsController {
    static final int FUNDING_DAYS = 180;
    static final int FUNDING_LIMIT = 200;
    static final int ROLES_PER_EVENT = 5;
    private static final String OPEN_LINKABLE_LISTING = """
            l.active AND (l.closes_at IS NULL OR l.closes_at > now()) AND l.canonical_url ~* '^https?://'
            """;
    private final JdbcClient jdbc;
    private final StudentAccounts accounts;

    InsightsController(JdbcClient jdbc, StudentAccounts accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    @GetMapping("/funding")
    Funding funding(@AuthenticationPrincipal OidcUser user) {
        accounts.account(user);
        // An event links to a company by its stored company_id, or else by an exact case-insensitive name match.
        // A known Greenhouse/Lever/Ashby board for that company is used when the event has none of its own.
        var events = jdbc.sql("""
                WITH recent AS (
                    SELECT e.*, COALESCE(e.company_id, (
                        SELECT c.id FROM catalogue.companies c WHERE lower(c.name) = lower(e.company)
                        ORDER BY c.created_at, c.id LIMIT 1)) AS linked_id
                    FROM catalogue.funding_events e
                    WHERE e.published_at > now() - make_interval(days => :days)
                    ORDER BY e.published_at DESC, e.id
                    LIMIT :limit
                )
                SELECT r.id, r.company, r.round, r.amount_text, r.amount_usd, r.lead_investors, r.sectors,
                    r.published_at, r.headline, r.article_url, r.board_kind, r.board_slug, r.board_checked_at, r.board_check_status,
                    r.linked_id, c.website_url, b.kind AS known_kind, b.board_slug AS known_slug,
                    b.last_successful_at AS known_checked_at
                FROM recent r
                LEFT JOIN catalogue.companies c ON c.id = r.linked_id
                LEFT JOIN LATERAL (
                    SELECT s.kind, s.board_slug, s.last_successful_at FROM catalogue.source_status s
                    WHERE c.name IS NOT NULL AND s.company = c.name AND s.category = 'company_board' AND s.enabled
                      AND s.kind IN ('greenhouse', 'lever', 'ashby') AND s.board_slug IS NOT NULL
                      AND s.last_successful_at > now() - interval '1 hour'
                    ORDER BY s.kind, s.board_slug LIMIT 1
                ) b ON true
                ORDER BY r.published_at DESC, r.id
                """).param("days", FUNDING_DAYS).param("limit", FUNDING_LIMIT)
                .query((rs, row) -> {
                    var amount = rs.getBigDecimal("amount_usd");
                    var ownSlug = rs.getString("board_slug");
                    boolean own = ownSlug != null;
                    return new EventRow(rs.getObject("id", UUID.class), rs.getString("company"), rs.getString("round"),
                            rs.getString("amount_text"), amount == null ? null : amount.longValue(),
                            rs.getString("lead_investors"), RecommendationController.strings(rs.getArray("sectors")),
                            RecommendationController.instant(rs, "published_at"), rs.getString("headline"),
                            rs.getString("article_url"),
                            own ? rs.getString("board_kind") : rs.getString("known_kind"),
                            own ? ownSlug : rs.getString("known_slug"),
                            own || rs.getString("known_slug") == null
                                    ? RecommendationController.instant(rs, "board_checked_at")
                                    : RecommendationController.instant(rs, "known_checked_at"),
                            rs.getObject("linked_id", UUID.class), rs.getString("website_url"),
                            rs.getString("board_check_status"));
                }).list();
        if (events.isEmpty()) return new Funding(List.of());

        var mentions = new HashMap<UUID, List<Mention>>();
        jdbc.sql("""
                SELECT m.event_id, m.article_url, m.headline, m.published_at, s.name AS feed
                FROM catalogue.funding_mentions m
                LEFT JOIN catalogue.source_status s ON s.id = m.feed_source_id
                WHERE m.event_id IN (:ids)
                ORDER BY m.published_at DESC NULLS LAST, m.id
                """).param("ids", events.stream().map(EventRow::id).toList()).query(rs -> {
                    var url = Links.http(rs.getString("article_url"));
                    if (url == null) return;
                    var feed = rs.getString("feed");
                    mentions.computeIfAbsent(rs.getObject("event_id", UUID.class), ignored -> new ArrayList<>())
                            .add(new Mention(feed != null ? feed : Links.host(url), url, rs.getString("headline"),
                                    RecommendationController.instant(rs, "published_at")));
                });

        var companies = events.stream().map(EventRow::companyId).filter(java.util.Objects::nonNull).distinct().toList();
        var listings = new HashMap<UUID, List<Role>>();
        if (!companies.isEmpty()) {
            jdbc.sql("""
                    SELECT l.id, l.company_id, l.title, l.location, l.canonical_url, l.internship_hint
                    FROM catalogue.listings l
                    WHERE l.company_id IN (:companies) AND %s
                      AND EXISTS (SELECT 1 FROM catalogue.listing_evidence evidence
                        WHERE evidence.listing_id = l.id AND evidence.observed_active
                          AND evidence.last_seen_at > now() - interval '1 hour')
                    ORDER BY COALESCE(l.posted_at, l.first_seen_at) DESC, l.id
                    """.formatted(OPEN_LINKABLE_LISTING)).param("companies", companies).query(rs -> {
                        var title = rs.getString("title");
                        listings.computeIfAbsent(rs.getObject("company_id", UUID.class), ignored -> new ArrayList<>())
                                .add(new Role(rs.getObject("id", UUID.class), title, rs.getString("location"),
                                        rs.getString("canonical_url"), rs.getBoolean("internship_hint") || Recommender.isInternship(title)));
                    });
        }

        return new Funding(events.stream().map(event -> {
            var roles = event.companyId() == null ? List.<Role>of() : listings.getOrDefault(event.companyId(), List.of());
            return new FundingEvent(event.id(), event.company(), event.round(), event.amountText(), event.amountUsd(),
                    event.leadInvestors(), event.sectors(), event.publishedAt(), event.headline(),
                    Links.http(event.articleUrl()), mentions.getOrDefault(event.id(), List.of()),
                    checkedHiring(event, roles));
        }).toList());
    }

    private static Hiring checkedHiring(EventRow event, List<Role> roles) {
        var tier = hiring(event.boardKind(), event.boardSlug(), event.checkedAt(), event.websiteUrl(), roles);
        if (!"funded".equals(tier.status()) || event.boardCheckStatus() == null) return tier;
        return new Hiring(event.boardCheckStatus(), tier.boardKind(), tier.careersUrl(), tier.openRoles(),
                tier.internships(), tier.checkedAt(), tier.roles());
    }

    /** Hiring tier from real data only: open internships, then open roles, then a verified board, else just funded. */
    static Hiring hiring(String boardKind, String boardSlug, Instant checkedAt, String websiteUrl, List<Role> roles) {
        int internships = (int) roles.stream().filter(Role::internship).count();
        String status;
        if (internships > 0) status = "internships";
        else if (!roles.isEmpty()) status = "open_roles";
        else if (checkedAt != null && Links.board(boardKind, boardSlug) != null) status = "board_verified";
        else status = "funded";
        var board = Links.board(boardKind, boardSlug);
        var shown = roles.stream().sorted(Comparator.comparing(role -> !role.internship())).limit(ROLES_PER_EVENT)
                .toList();
        return new Hiring(status, boardSlug == null ? null : boardKind,
                board != null ? board : Links.http(websiteUrl), roles.size(), internships, checkedAt, shown);
    }

    @GetMapping("/sources")
    SourcesResponse sources(@AuthenticationPrincipal OidcUser user) {
        accounts.account(user);
        var now = Instant.now();
        var sources = jdbc.sql("""
                SELECT id, name, kind, category, origin, enabled, company, company_url, endpoint_url, board_slug,
                    last_successful_window, last_state, last_error, last_attempt, last_window, next_run_at,
                    active_listings, internship_listings, funding_mentions, last_successful_at, last_attempt_at, completed_at
                FROM catalogue.source_status
                ORDER BY category, lower(name), id
                """).query((rs, row) -> {
                    var category = rs.getString("category");
                    var kind = rs.getString("kind");
                    var enabled = rs.getBoolean("enabled");
                    var lastSuccess = RecommendationController.instant(rs, "last_successful_at");
                    var successfulWindow = RecommendationController.instant(rs, "last_successful_window");
                    var state = rs.getString("last_state");
                    var attempt = (Integer) rs.getObject("last_attempt");
                    var health = SourceHealth.classify(new SourceHealth.Status(category, enabled, lastSuccess != null ? lastSuccess : successfulWindow, state,
                            attempt, RecommendationController.instant(rs, "next_run_at")), now);
                    // A funding feed's public site is the origin of its feed URL; boards link to the company site.
                    var website = Links.http(rs.getString("company_url"));
                    if (website == null && "funding_feed".equals(category)) website = Links.origin(rs.getString("endpoint_url"));
                    return new SourceStatus(rs.getObject("id", UUID.class), rs.getString("name"), kind, category,
                            rs.getString("origin"), enabled, rs.getString("company"), website,
                            Links.board(kind, rs.getString("board_slug")), health, lastSuccess, state,
                            rs.getString("last_error"), RecommendationController.instant(rs, "last_attempt_at"),
                            rs.getInt("active_listings"), rs.getInt("internship_listings"), rs.getInt("funding_mentions"), successfulWindow, RecommendationController.instant(rs, "completed_at"));
                }).list();
        var connected = new HashMap<String, Integer>();
        for (var source : sources) if (source.enabled() && (source.lastSuccessAt() != null || source.lastSuccessfulWindow() != null)) {
            connected.merge("funding_feed".equals(source.kind()) ? Links.host(source.websiteUrl()) : source.kind(), 1, Integer::sum);
        }
        var platforms = jdbc.sql("""
                SELECT slug, name, category, website_url, integration, status, note, source_kind
                FROM catalogue.platforms ORDER BY sort_order, slug
                """).query((rs, row) -> {
                    var kind = rs.getString("source_kind");
                    return new Platform(rs.getString("slug"), rs.getString("name"), rs.getString("category"),
                            Links.http(rs.getString("website_url")), rs.getString("integration"), rs.getString("status"),
                            rs.getString("note"), kind, kind == null ? 0 : connected.getOrDefault("funding_feed".equals(kind)
                                    ? Links.host(rs.getString("website_url")) : kind, 0));
                }).list();
        int uniqueOpenListings = jdbc.sql("SELECT count(*) FROM catalogue.listings l WHERE " + OPEN_LINKABLE_LISTING)
                .query(Integer.class).single();
        return new SourcesResponse(sources, platforms, uniqueOpenListings);
    }

    @GetMapping("/suggestions")
    SuggestionsResponse suggestions(@AuthenticationPrincipal OidcUser user, @RequestParam(required = false) String field,
                                    @RequestParam(required = false, defaultValue = "") String q) {
        accounts.account(user);
        var parsed = Suggestions.Field.parse(field);
        if (parsed == null || q.length() > Suggestions.MAX_QUERY || q.indexOf('\0') >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid suggestion request");
        }
        var column = parsed == Suggestions.Field.ROLES ? "l.title" : "l.location";
        var catalogue = jdbc.sql("""
                SELECT %1$s AS value, count(*) AS n FROM catalogue.listings l
                WHERE %2$s AND %1$s IS NOT NULL
                GROUP BY %1$s
                """.formatted(column, OPEN_LINKABLE_LISTING))
                .query((rs, row) -> new Suggestions.Counted(rs.getString("value"), rs.getInt("n"))).list();
        return new SuggestionsResponse(Suggestions.suggest(parsed, q, catalogue));
    }

    private record EventRow(UUID id, String company, String round, String amountText, Long amountUsd,
                            String leadInvestors, List<String> sectors, Instant publishedAt, String headline,
                            String articleUrl, String boardKind, String boardSlug, Instant checkedAt, UUID companyId,
                            String websiteUrl, String boardCheckStatus) {}

    record Funding(List<FundingEvent> events) {}
    record FundingEvent(UUID id, String company, String round, String amountText, Long amountUsd,
                        String leadInvestors, List<String> sectors, Instant publishedAt, String headline,
                        String articleUrl, List<Mention> mentions, Hiring hiring) {}
    record Mention(String feed, String url, String headline, Instant publishedAt) {}
    record Hiring(String status, String boardKind, String careersUrl, int openRoles, int internships,
                  Instant checkedAt, List<Role> roles) {}
    record Role(UUID id, String title, String location, String url, boolean internship) {}

    record SourcesResponse(List<SourceStatus> sources, List<Platform> platforms, int uniqueOpenListings) {}
    record SourceStatus(UUID id, String name, String kind, String category, String origin, boolean enabled,
                        String company, String websiteUrl, String boardUrl, String health, Instant lastSuccessAt,
                        String lastState, String lastError, Instant lastAttemptAt, int activeListings,
                        int internshipListings, int fundingMentions, Instant lastSuccessfulWindow, Instant completedAt) {}
    record Platform(String slug, String name, String category, String websiteUrl, String integration, String status,
                    String note, String sourceKind, int connectedSources) {}

    record SuggestionsResponse(List<Suggestions.Suggestion> suggestions) {}
}

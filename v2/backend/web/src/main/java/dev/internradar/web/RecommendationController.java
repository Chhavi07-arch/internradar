package dev.internradar.web;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Synchronous reads of the shared catalogue plus per-student saves. Never enqueues research. */
@RestController
@RequestMapping("/api")
class RecommendationController {
    // Location is now a hard filter, so rank across the whole current catalogue (thousands of rows).
    private static final int SHORTLIST = 5000;
    private static final int SAVES_LIMIT = 500;
    // Match the ingestion limits for structured compensation labels.
    private static final int COMPENSATION_LIMIT = 6;
    private static final int COMPENSATION_LENGTH = 240;
    private static final String IS_OPEN = "(l.active AND (l.closes_at IS NULL OR l.closes_at > now()))";
    // Description is untrusted HTML: it is read only for matching and never returned.
    private static final String LISTING_COLUMNS = """
            l.id, l.title, c.name AS company, l.location, l.canonical_url AS url, l.posted_at, l.first_seen_at,
            l.internship_hint, l.remote_hint, l.closes_on, l.closes_at, %s AS is_open,
            left(l.description, 4000) AS description
            """.formatted(IS_OPEN);
    // Only listings with an http(s) URL are shown or saved, so a stored URL can never become a script link.
    private static final String LINKABLE = "l.canonical_url ~* '^https?://'";
    private final JdbcClient jdbc;
    private final StudentAccounts accounts;
    private final JsonMapper json;

    RecommendationController(JdbcClient jdbc, StudentAccounts accounts, JsonMapper json) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.json = json;
    }

    @GetMapping("/recommendations")
    Recommendations recommendations(@AuthenticationPrincipal OidcUser user) {
        UUID id = accounts.account(user);
        var preferences = preferences(accounts.profile(id));
        var now = Instant.now();
        var shortlist = jdbc.sql("""
                SELECT %s FROM catalogue.listings l JOIN catalogue.companies c ON c.id = l.company_id
                WHERE l.active AND (l.closes_at IS NULL OR l.closes_at > now()) AND %s
                ORDER BY COALESCE(l.posted_at, l.first_seen_at) DESC, l.id
                LIMIT :limit
                """.formatted(LISTING_COLUMNS, LINKABLE)).param("limit", SHORTLIST)
                .query(RecommendationController::listing).list();
        var ranked = preferences == null ? Recommender.recent(shortlist, now)
                : Recommender.personalized(shortlist, preferences, now);
        int catalogueSize = jdbc.sql("""
                SELECT count(*) FROM catalogue.listings l
                WHERE l.active AND (l.closes_at IS NULL OR l.closes_at > now())
                """).query(Integer.class).single();
        var ids = ranked.stream().map(r -> r.listing().id()).toList();
        var saved = savedAmong(id, ids);
        var sources = sourcesOf(ids);
        var compensation = compensationOf(ids);
        return new Recommendations(preferences != null, catalogueSize,
                ranked.stream().map(r -> item(r, saved.contains(r.listing().id()), sources, compensation)).toList());
    }

    @GetMapping("/listings/{listingId}/evidence")
    List<Evidence> evidence(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId) {
        accounts.account(user);
        return jdbc.sql("""
                SELECT kind, board_slug, external_id, source_url, last_seen_at, observed_active, compensation
                FROM catalogue.listing_evidence WHERE listing_id = :id
                ORDER BY last_seen_at DESC, kind, board_slug, external_id LIMIT 50
                """).param("id", listingId).query((rs, row) -> new Evidence(rs.getString("kind"),
                rs.getString("board_slug"), rs.getString("external_id"), Links.http(rs.getString("source_url")),
                instant(rs, "last_seen_at"), rs.getBoolean("observed_active"), compensation(rs.getString("compensation")))).list();
    }

    record Evidence(String kind, String board, String sourceId, String url, Instant lastObservedAt,
                    boolean observedActive, List<String> compensation) {}

    @GetMapping("/listings/{listingId}/details")
    Details details(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId) {
        accounts.account(user);
        // Current source permissions allow link-first coverage, not reuse of stored descriptions
        // (see docs/source-evidence-v2.md). Empty sections mean no permitted excerpt is available.
        return jdbc.sql("""
                SELECT l.canonical_url AS url, l.title, c.name AS company, l.location, l.closes_at, l.closes_on,
                       %s AS is_open, COALESCE(l.description ~ '[^[:space:]]', false) AS description_present
                FROM catalogue.listings l JOIN catalogue.companies c ON c.id = l.company_id
                WHERE l.id = :id AND %s
                """.formatted(IS_OPEN, LINKABLE)).param("id", listingId)
                .query((rs, row) -> new Details(listingId, Links.http(rs.getString("url")), rs.getString("title"),
                        rs.getString("company"), rs.getString("location"), rs.getBoolean("is_open"),
                        instant(rs, "closes_at"), rs.getObject("closes_on", LocalDate.class),
                        rs.getBoolean("description_present") ? "captured_not_displayed" : "not_observed",
                        List.of(), List.of(), List.of(), List.of(), List.of()))
                .optional().filter(details -> details.url() != null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    record Details(UUID id, String url, String title, String company, String location, boolean active,
                   Instant closesAt, LocalDate closesOn, String contextAvailability, List<String> overview,
                   List<String> responsibilities, List<String> requiredQualifications,
                   List<String> preferredQualifications, List<String> eligibility) {}

    @GetMapping("/browse")
    ListingPage browse(@AuthenticationPrincipal OidcUser user,
                       @RequestParam(defaultValue = "") String q,
                       @RequestParam(defaultValue = "") String location,
                       @RequestParam(defaultValue = "") String source,
                       @RequestParam(defaultValue = "false") boolean internships,
                       @RequestParam(defaultValue = "0") int page) {
        return listingPage(user, q, location, source, internships, page, false);
    }

    @GetMapping("/saves/page")
    ListingPage savedPage(@AuthenticationPrincipal OidcUser user,
                          @RequestParam(defaultValue = "") String q,
                          @RequestParam(defaultValue = "false") boolean internships,
                          @RequestParam(defaultValue = "0") int page) {
        return listingPage(user, q, "", "", internships, page, true);
    }

    private ListingPage listingPage(OidcUser user, String q, String location, String source,
                                    boolean internships, int page, boolean savedOnly) {
        if (q.length() > 120 || location.length() > 80 || source.length() > 40 || page < 0 || page > 10000
                || (q + location + source).indexOf(0) >= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        UUID account = accounts.account(user);
        String join = savedOnly ? "JOIN app.saves s ON s.listing_id = l.id AND s.account_id = :account" : "";
        String open = savedOnly ? "true" : "l.active AND (l.closes_at IS NULL OR l.closes_at > now())";
        String order = savedOnly ? "s.saved_at DESC" : "COALESCE(l.posted_at, l.first_seen_at) DESC";
        var query = jdbc.sql("""
                SELECT %s FROM catalogue.listings l JOIN catalogue.companies c ON c.id = l.company_id %s
                WHERE %s AND %s
                AND (strpos(lower(l.title),lower(:q)) > 0 OR strpos(lower(c.name),lower(:q)) > 0 OR :q = '')
                AND (:location = '' OR strpos(lower(coalesce(l.location,'')),lower(:location)) > 0)
                AND (:source = '' OR EXISTS (SELECT 1 FROM catalogue.listing_sources v
                      WHERE v.listing_id = l.id AND v.kind = :source))
                AND (NOT :internships OR l.internship_hint IS TRUE OR
                      l.title ~* '\\m(interns?|internships?|trainees?|apprentices?|apprenticeships?)\\M')
                ORDER BY %s, l.id LIMIT 26 OFFSET :offset
                """.formatted(LISTING_COLUMNS, join, open, LINKABLE, order))
                .param("q", q.strip()).param("location", location.strip()).param("source", source.strip())
                .param("internships", internships).param("offset", page * 25);
        if (savedOnly) query.param("account", account);
        var rows = query.query(RecommendationController::listing).list();
        var shown = rows.stream().limit(25).toList();
        var ids = shown.stream().map(Recommender.Listing::id).toList();
        var saved = savedAmong(account, ids);
        var kinds = sourcesOf(ids);
        var compensation = compensationOf(ids);
        var profile = preferences(accounts.profile(account));
        var now = Instant.now();
        return new ListingPage(shown.stream().map(l -> item(Recommender.score(l, profile, now), saved.contains(l.id()), kinds, compensation)).toList(), rows.size() > 25);
    }

    record ListingPage(List<Item> items, boolean hasMore) {}

    @GetMapping("/saves")
    Saves saves(@AuthenticationPrincipal OidcUser user) {
        UUID id = accounts.account(user);
        var preferences = preferences(accounts.profile(id));
        var now = Instant.now();
        var listings = savedListings(id);
        var ids = listings.stream().map(Recommender.Listing::id).toList();
        var sources = sourcesOf(ids);
        var compensation = compensationOf(ids);
        return new Saves(listings.stream()
                .map(listing -> item(Recommender.score(listing, preferences, now), true, sources, compensation)).toList());
    }

    /**
     * Deadlines across the student's own scope: every personalized match (not capped to the feed size) plus
     * their saves. Only explicit closes_at values are used; a deadline is never inferred from posting age.
     * Dates are grouped by the Asia/Kolkata calendar (see {@link Deadlines}).
     */
    @GetMapping("/deadlines")
    DeadlineResponse deadlines(@AuthenticationPrincipal OidcUser user) {
        UUID id = accounts.account(user);
        var preferences = preferences(accounts.profile(id));
        var now = Instant.now();
        var scope = new LinkedHashMap<UUID, Recommender.Ranked>();
        if (preferences != null) {
            // Open listings, plus those whose deadline passed within the expired window.
            var candidates = jdbc.sql("""
                    SELECT %s FROM catalogue.listings l JOIN catalogue.companies c ON c.id = l.company_id
                    WHERE l.active AND (l.closes_at IS NULL OR l.closes_at > :expiredSince) AND %s
                    ORDER BY COALESCE(l.posted_at, l.first_seen_at) DESC, l.id
                    LIMIT :limit
                    """.formatted(LISTING_COLUMNS, LINKABLE))
                    .param("expiredSince", OffsetDateTime.ofInstant(now.minus(Deadlines.EXPIRED_WINDOW), ZoneOffset.UTC))
                    .param("limit", SHORTLIST).query(RecommendationController::listing).list();
            for (var ranked : Recommender.matches(candidates, preferences, now)) scope.put(ranked.listing().id(), ranked);
        }
        var savedIds = new HashSet<UUID>();
        for (var listing : savedListings(id)) {
            savedIds.add(listing.id());
            scope.putIfAbsent(listing.id(), Recommender.score(listing, preferences, now));
        }
        int unknown = 0, upcoming = 0, expired = 0;
        var placed = new ArrayList<Map.Entry<Recommender.Ranked, Deadlines.Placement>>();
        for (var ranked : scope.values()) {
            var closesAt = ranked.listing().closesAt();
            if (closesAt == null) {
                unknown++;
                continue;
            }
            var placement = Deadlines.place(closesAt, ranked.listing().closesOn(), now);
            if (placement == null) continue;
            // A withdrawn listing with a future deadline is not an upcoming opportunity.
            if (placement.group() != Deadlines.Group.EXPIRED && !ranked.listing().active()) continue;
            if (placement.group() == Deadlines.Group.EXPIRED) expired++;
            else upcoming++;
            placed.add(Map.entry(ranked, placement));
        }
        // Earliest upcoming deadline first; expired last, most recently expired first.
        placed.sort(Comparator.<Map.Entry<Recommender.Ranked, Deadlines.Placement>, Boolean>comparing(
                        e -> e.getValue().group() == Deadlines.Group.EXPIRED)
                .thenComparing(e -> e.getValue().group() == Deadlines.Group.EXPIRED
                        ? e.getKey().listing().closesAt().getEpochSecond() * -1
                        : e.getKey().listing().closesAt().getEpochSecond())
                .thenComparing(e -> e.getKey().listing().id()));
        var ids = placed.stream().map(e -> e.getKey().listing().id()).toList();
        var sources = sourcesOf(ids);
        var compensation = compensationOf(ids);
        var saved = savedIds;
        return new DeadlineResponse(upcoming, unknown, expired, placed.stream().map(e -> {
            var item = item(e.getKey(), saved.contains(e.getKey().listing().id()), sources, compensation);
            return DeadlineItem.of(item, e.getValue().group().value, e.getValue().daysRemaining());
        }).toList());
    }

    @PutMapping("/saves/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId) {
        UUID id = accounts.account(user);
        int inserted = jdbc.sql("""
                INSERT INTO app.saves (account_id, listing_id)
                SELECT :account, l.id FROM catalogue.listings l WHERE l.id = :listing AND %s
                ON CONFLICT (account_id, listing_id) DO NOTHING
                """.formatted(LINKABLE)).param("account", id).param("listing", listingId).update();
        if (inserted == 0 && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM catalogue.listings l WHERE l.id = :listing AND %s)"
                .formatted(LINKABLE)).param("listing", listingId).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @DeleteMapping("/saves/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unsave(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId) {
        // Scoped to the session's account, so another student's save is never affected.
        jdbc.sql("DELETE FROM app.saves WHERE account_id = :account AND listing_id = :listing")
                .param("account", accounts.account(user)).param("listing", listingId).update();
    }

    private List<Recommender.Listing> savedListings(UUID account) {
        return jdbc.sql("""
                SELECT %s FROM app.saves s
                JOIN catalogue.listings l ON l.id = s.listing_id
                JOIN catalogue.companies c ON c.id = l.company_id
                WHERE s.account_id = :account AND %s
                ORDER BY s.saved_at DESC, l.id
                LIMIT :limit
                """.formatted(LISTING_COLUMNS, LINKABLE)).param("account", account).param("limit", SAVES_LIMIT)
                .query(RecommendationController::listing).list();
    }

    /** Distinct public board kinds (e.g. greenhouse) that have seen each listing. */
    private Map<UUID, List<String>> sourcesOf(List<UUID> listingIds) {
        if (listingIds.isEmpty()) return Map.of();
        var result = new HashMap<UUID, List<String>>();
        jdbc.sql("""
                SELECT listing_id, array_agg(DISTINCT kind ORDER BY kind) AS kinds
                FROM catalogue.listing_sources WHERE listing_id IN (:ids) GROUP BY listing_id
                """).param("ids", listingIds).query(rs -> {
                    result.put(rs.getObject("listing_id", UUID.class), strings(rs.getArray("kinds")));
                });
        return result;
    }

    /** Only one distinct compensation excerpt across current sightings is safe to show without context. */
    private Map<UUID, String> compensationOf(List<UUID> listingIds) {
        if (listingIds.isEmpty()) return Map.of();
        var result = new HashMap<UUID, String>();
        jdbc.sql("""
                SELECT listing_id, min(pay.value #>> '{}') AS excerpt
                FROM catalogue.listing_evidence
                CROSS JOIN LATERAL jsonb_array_elements(compensation) AS pay(value)
                WHERE listing_id IN (:ids) AND observed_active AND jsonb_typeof(pay.value) = 'string'
                GROUP BY listing_id HAVING count(DISTINCT pay.value) = 1
                """).param("ids", listingIds).query(rs -> {
                    var excerpt = compensationText(rs.getString("excerpt"));
                    if (excerpt != null) result.put(rs.getObject("listing_id", UUID.class), excerpt);
                });
        return result;
    }

    private List<String> compensation(String raw) {
        if (raw == null) return List.of();
        var values = json.readTree(raw); // PostgreSQL supplies valid JSONB, not an arbitrary string.
        if (!values.isArray()) return List.of();
        var excerpts = new ArrayList<String>();
        for (var value : values) {
            var excerpt = value.isString() ? compensationText(value.asString()) : null;
            if (excerpt != null && !excerpts.contains(excerpt)) excerpts.add(excerpt);
            if (excerpts.size() == COMPENSATION_LIMIT) break;
        }
        return List.copyOf(excerpts);
    }

    private static String compensationText(String value) {
        // A structured pay label is plain text, never markup. Reject instead of truncating a range.
        if (value == null || value.isBlank() || value.length() > COMPENSATION_LENGTH
                || value.indexOf('<') >= 0 || value.indexOf('>') >= 0
                || value.codePoints().anyMatch(Character::isISOControl)) return null;
        return value.strip();
    }

    static List<String> strings(java.sql.Array array) throws SQLException {
        if (array == null) return List.of();
        var values = new ArrayList<String>();
        for (Object value : (Object[]) array.getArray()) if (value != null) values.add(value.toString());
        return List.copyOf(values);
    }

    private Set<UUID> savedAmong(UUID account, List<UUID> listingIds) {
        if (listingIds.isEmpty()) return Set.of();
        return new HashSet<>(jdbc.sql("""
                SELECT listing_id FROM app.saves WHERE account_id = :account AND listing_id IN (:ids)
                """).param("account", account).param("ids", listingIds).query(UUID.class).list());
    }

    private static Recommender.Preferences preferences(StudentController.Profile profile) {
        if (profile == null || !"completed".equals(profile.status()) || profile.roles() == null
                || profile.roles().isEmpty()) {
            return null;
        }
        return new Recommender.Preferences(profile.roles(),
                profile.locations() == null ? List.of() : profile.locations(), profile.remote(),
                StudentController.INTERNSHIPS.equals(profile.employmentPreference()));
    }

    private static Recommender.Listing listing(ResultSet rs, int row) throws SQLException {
        return new Recommender.Listing(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("company"),
                rs.getString("location"), rs.getString("url"), rs.getString("description"),
                instant(rs, "posted_at"), instant(rs, "first_seen_at"), rs.getBoolean("is_open"),
                instant(rs, "closes_at"), rs.getBoolean("internship_hint"), rs.getBoolean("remote_hint"), rs.getObject("closes_on", LocalDate.class));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Item item(Recommender.Ranked ranked, boolean saved, Map<UUID, List<String>> sources,
                             Map<UUID, String> compensation) {
        var listing = ranked.listing();
        return new Item(listing.id(), listing.title(), listing.company(), listing.location(), listing.url(),
                listing.postedAt(), listing.firstSeenAt(), ranked.internship(), ranked.score(), ranked.reasons(),
                "not_specified", saved, listing.active(), listing.closesAt(),
                sources.getOrDefault(listing.id(), List.of()), Recommender.remoteRegion(listing), listing.closesOn(),
                compensation.get(listing.id()));
    }

    record Recommendations(boolean personalized, int catalogueSize, List<Item> items) {}
    record Saves(List<Item> items) {}
    record Item(UUID id, String title, String company, String location, String url, Instant postedAt,
                Instant firstSeenAt, boolean internship, int score, List<String> reasons, String eligibility,
                boolean saved, boolean active, Instant closesAt, List<String> sources, String remoteRegion, LocalDate closesOn,
                String compensation) {}
    record DeadlineResponse(int upcomingCount, int unknownCount, int expiredCount, List<DeadlineItem> items) {}
    /** An {@link Item} plus its deadline group and Asia/Kolkata calendar days remaining. */
    record DeadlineItem(UUID id, String title, String company, String location, String url, Instant postedAt,
                        Instant firstSeenAt, boolean internship, int score, List<String> reasons, String eligibility,
                        boolean saved, boolean active, Instant closesAt, List<String> sources, LocalDate closesOn, String compensation, String group,
                        int daysRemaining) {
        static DeadlineItem of(Item item, String group, int daysRemaining) {
            return new DeadlineItem(item.id(), item.title(), item.company(), item.location(), item.url(),
                    item.postedAt(), item.firstSeenAt(), item.internship(), item.score(), item.reasons(),
                    item.eligibility(), item.saved(), item.active(), item.closesAt(), item.sources(), item.closesOn(), item.compensation(), group,
                    daysRemaining);
        }
    }
}

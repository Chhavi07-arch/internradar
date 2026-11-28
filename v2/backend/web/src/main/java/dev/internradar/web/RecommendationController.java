package dev.internradar.web;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Synchronous reads of the shared catalogue plus per-student saves. Never enqueues research. */
@RestController
@RequestMapping("/api")
class RecommendationController {
    // Location is now a hard filter, so rank across the whole current catalogue (thousands of rows).
    private static final int SHORTLIST = 5000;
    private static final int SAVES_LIMIT = 500;
    // Description is untrusted HTML: it is read only for matching and never returned.
    private static final String LISTING_COLUMNS = """
            l.id, l.title, c.name AS company, l.location, l.canonical_url AS url, l.posted_at, l.first_seen_at,
            (l.active AND (l.closes_at IS NULL OR l.closes_at > now())) AS is_open,
            left(l.description, 4000) AS description
            """;
    // Only listings with an http(s) URL are shown or saved, so a stored URL can never become a script link.
    private static final String LINKABLE = "l.canonical_url ~* '^https?://'";
    private final JdbcClient jdbc;
    private final StudentAccounts accounts;

    RecommendationController(JdbcClient jdbc, StudentAccounts accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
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
        var saved = savedAmong(id, ranked.stream().map(r -> r.listing().id()).toList());
        return new Recommendations(preferences != null, catalogueSize,
                ranked.stream().map(r -> item(r, saved.contains(r.listing().id()))).toList());
    }

    @GetMapping("/saves")
    Saves saves(@AuthenticationPrincipal OidcUser user) {
        UUID id = accounts.account(user);
        var preferences = preferences(accounts.profile(id));
        var now = Instant.now();
        var listings = jdbc.sql("""
                SELECT %s FROM app.saves s
                JOIN catalogue.listings l ON l.id = s.listing_id
                JOIN catalogue.companies c ON c.id = l.company_id
                WHERE s.account_id = :account AND %s
                ORDER BY s.saved_at DESC, l.id
                LIMIT :limit
                """.formatted(LISTING_COLUMNS, LINKABLE)).param("account", id).param("limit", SAVES_LIMIT)
                .query(RecommendationController::listing).list();
        return new Saves(listings.stream().map(listing -> item(Recommender.score(listing, preferences, now), true))
                .toList());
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
                profile.locations() == null ? List.of() : profile.locations(), profile.remote());
    }

    private static Recommender.Listing listing(ResultSet rs, int row) throws SQLException {
        return new Recommender.Listing(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("company"),
                rs.getString("location"), rs.getString("url"), rs.getString("description"),
                instant(rs, "posted_at"), instant(rs, "first_seen_at"), rs.getBoolean("is_open"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Item item(Recommender.Ranked ranked, boolean saved) {
        var listing = ranked.listing();
        return new Item(listing.id(), listing.title(), listing.company(), listing.location(), listing.url(),
                listing.postedAt(), listing.firstSeenAt(), ranked.internship(), ranked.score(), ranked.reasons(),
                "not_specified", saved, listing.active());
    }

    record Recommendations(boolean personalized, int catalogueSize, List<Item> items) {}
    record Saves(List<Item> items) {}
    record Item(UUID id, String title, String company, String location, String url, Instant postedAt,
                Instant firstSeenAt, boolean internship, int score, List<String> reasons, String eligibility,
                boolean saved, boolean active) {}
}

package dev.internradar.web;

import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Per-listing private edits and append-only, byte-exact approved exports. */
@RestController
@RequestMapping("/api")
class StudioController {
    private static final String JOB = "/listings/{listingId}/studio";
    private static final CacheControl PRIVATE_NO_STORE = CacheControl.noStore().cachePrivate();
    private static final TypeReference<List<String>> LINE_TYPE = new TypeReference<>() {};
    private final JdbcClient jdbc;
    private final StudentAccounts accounts;
    private final PortfolioStore portfolios;
    private final JsonMapper json;

    StudioController(JdbcClient jdbc, StudentAccounts accounts, PortfolioStore portfolios, JsonMapper json) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.portfolios = portfolios;
        this.json = json;
    }

    @ModelAttribute
    void privateResponses(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, PRIVATE_NO_STORE.getHeaderValue());
    }

    @GetMapping(JOB)
    Workspace get(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId,
                  @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
        pagination(limit, offset);
        UUID owner = accounts.account(user);
        var history = jdbc.sql("""
                SELECT id, lines::text, created_at FROM app.studio_snapshots
                WHERE account_id = :owner AND listing_id = :listing
                ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset
                """).param("owner", owner).param("listing", listingId).param("limit", limit).param("offset", offset)
                .query((rs, row) -> snapshot(rs)).list();
        if (history.isEmpty() && !(offset > 0 && hasSnapshots(owner, listingId))) listing(listingId);
        return new Workspace(draft(owner, listingId), history);
    }

    @PostMapping(JOB + "/suggest")
    StudioEngine.Suggestion suggest(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId,
                                    @RequestBody(required = false) Selection input) {
        UUID owner = accounts.account(user);
        var sources = sources(owner, listing(listingId));
        return StudioEngine.suggest(sources.facts(), sources.context(), sources.portfolio(),
                input == null ? null : input.selectedRepositories());
    }

    @PutMapping(JOB + "/draft")
    @Transactional
    Draft save(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId, @RequestBody Edits input) {
        var lines = StudioEngine.editableLines(input.lines(), false);
        UUID owner = accounts.account(user);
        String digest = digest(owner, sources(owner, listing(listingId)), lines);
        return jdbc.sql("""
                INSERT INTO app.studio_drafts (account_id, listing_id, lines, digest)
                VALUES (:owner, :listing, CAST(:lines AS jsonb), :digest)
                ON CONFLICT (account_id, listing_id) DO UPDATE
                SET lines = excluded.lines, digest = excluded.digest, updated_at = now()
                RETURNING updated_at
                """).param("owner", owner).param("listing", listingId).param("lines", json.writeValueAsString(lines))
                .param("digest", digest).query((rs, row) -> new Draft(lines, instant(rs, "updated_at"), digest)).single();
    }

    @PostMapping(JOB + "/snapshots")
    @Transactional
    Snapshot approve(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId, @RequestBody Approval input) {
        var lines = StudioEngine.editableLines(input.lines(), true);
        UUID owner = accounts.account(user);
        var source = sources(owner, listing(listingId));
        var saved = draft(owner, listingId);
        if (saved == null || !saved.lines().equals(lines) || !saved.digest().equals(input.digest())
                || !saved.digest().equals(digest(owner, source, lines))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The draft or its sources changed. Save and review the current lines before approving again.");
        }
        var previous = jdbc.sql("""
                SELECT id, lines::text, created_at FROM app.studio_snapshots
                WHERE account_id = :owner AND listing_id = :listing AND digest = :digest
                """).param("owner", owner).param("listing", listingId).param("digest", saved.digest())
                .query((rs, row) -> snapshot(rs)).optional();
        if (previous.isPresent()) return previous.get();
        // The account upsert locks this student's row until commit, serializing saves and approvals.
        byte[] pdf = StudioPdf.render(lines);
        return jdbc.sql("""
                INSERT INTO app.studio_snapshots (account_id, listing_id, listing_title, listing_company, lines, digest, provenance, pdf)
                VALUES (:owner, :listing, :title, :company, CAST(:lines AS jsonb), :digest, CAST(:provenance AS jsonb), :pdf)
                RETURNING id, lines::text, created_at
                """).param("owner", owner).param("listing", listingId).param("title", source.listing().title())
                .param("company", source.listing().company()).param("lines", json.writeValueAsString(lines))
                .param("digest", saved.digest()).param("provenance", json.writeValueAsString(source)).param("pdf", pdf).query((rs, row) -> snapshot(rs)).single();
    }

    @GetMapping(JOB + "/snapshots/{id}/pdf")
    ResponseEntity<byte[]> pdf(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId, @PathVariable UUID id) {
        byte[] data = jdbc.sql("""
                SELECT pdf FROM app.studio_snapshots WHERE account_id = :owner AND listing_id = :listing AND id = :id
                """).param("owner", accounts.account(user)).param("listing", listingId).param("id", id)
                .query((rs, row) -> rs.getBytes("pdf")).optional().orElseThrow(StudioController::notFound);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("resume-" + id + ".pdf").build().toString()).body(data);
    }

    @GetMapping("/studio/history")
    List<History> history(@AuthenticationPrincipal OidcUser user, @RequestParam(defaultValue = "50") int limit,
                          @RequestParam(defaultValue = "0") int offset) {
        pagination(limit, offset);
        return jdbc.sql("""
                SELECT id, listing_id, listing_title, listing_company, created_at FROM app.studio_snapshots
                WHERE account_id = :owner ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset
                """).param("owner", accounts.account(user)).param("limit", limit).param("offset", offset)
                .query((rs, row) -> new History(rs.getObject("id", UUID.class), rs.getObject("listing_id", UUID.class),
                        rs.getString("listing_title"), rs.getString("listing_company"), instant(rs, "created_at"))).list();
    }

    private Draft draft(UUID owner, UUID listing) {
        return jdbc.sql("""
                SELECT lines::text, updated_at, digest FROM app.studio_drafts WHERE account_id = :owner AND listing_id = :listing
                """).param("owner", owner).param("listing", listing).query((rs, row) -> new Draft(
                json.readValue(rs.getString("lines"), LINE_TYPE), instant(rs, "updated_at"), rs.getString("digest")))
                .optional().orElse(null);
    }

    private boolean hasSnapshots(UUID owner, UUID listing) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM app.studio_snapshots WHERE account_id = :owner AND listing_id = :listing)")
                .param("owner", owner).param("listing", listing).query(Boolean.class).single();
    }

    private ResumeDrafts.Listing listing(UUID id) {
        return jdbc.sql("""
                SELECT l.title, c.name AS company, l.canonical_url AS url FROM catalogue.listings l
                JOIN catalogue.companies c ON c.id = l.company_id WHERE l.id = :id
                """).param("id", id).query((rs, row) -> new ResumeDrafts.Listing(id, rs.getString("title"),
                rs.getString("company"), Links.http(rs.getString("url"))))
                .optional().filter(value -> value.url() != null).orElseThrow(StudioController::notFound);
    }

    private Sources sources(UUID owner, ResumeDrafts.Listing listing) {
        var facts = jdbc.sql("SELECT document::text FROM app.resume_facts WHERE account_id = :owner").param("owner", owner)
                .query(String.class).optional().map(value -> json.readValue(value, ResumeDrafts.Facts.class))
                .orElseGet(ResumeDrafts::emptyFacts);
        var context = jdbc.sql("""
                SELECT document::text FROM app.listing_contexts WHERE account_id = :owner AND listing_id = :listing
                """).param("owner", owner).param("listing", listing.id()).query(String.class).optional()
                .map(value -> json.readValue(value, ListingContext.class)).orElse(ListingContext.EMPTY);
        return new Sources(listing, facts, context, portfolios.get(owner));
    }

    private String digest(UUID owner, Sources sources, List<String> lines) {
        try {
            byte[] input = json.writeValueAsString(new Review("studio-v1", owner, sources, lines)).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Snapshot snapshot(ResultSet rs) throws SQLException {
        return new Snapshot(rs.getObject("id", UUID.class), json.readValue(rs.getString("lines"), LINE_TYPE), instant(rs, "created_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static void pagination(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw ResumeDrafts.invalid("Invalid history pagination");
    }

    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }

    record Selection(List<String> selectedRepositories) {}
    record Edits(List<String> lines) {}
    record Approval(List<String> lines, String digest) {}
    record Draft(List<String> lines, Instant updatedAt, String digest) {}
    record Snapshot(UUID id, List<String> lines, Instant createdAt) {}
    record History(UUID id, UUID listingId, String title, String company, Instant createdAt) {}
    record Workspace(Draft draft, List<Snapshot> history) {}
    private record Sources(ResumeDrafts.Listing listing, ResumeDrafts.Facts facts, ListingContext context,
                           Portfolio portfolio) {}
    private record Review(String version, UUID owner, Sources sources, List<String> lines) {}
}

package dev.internradar.web;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.http.HttpServletResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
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

/** Student-private resume facts and append-only approved versions. */
@RestController
@RequestMapping("/api/resume")
class ResumeController {
    private static final CacheControl PRIVATE_NO_STORE = CacheControl.noStore().cachePrivate();
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final TypeReference<List<ResumeDrafts.Evidence>> EVIDENCE_TYPE = new TypeReference<>() {};
    private static final String SUMMARY_COLUMNS = "id, created_at, listing_id, listing_title, listing_company, listing_url, digest";
    private final JdbcClient jdbc;
    private final StudentAccounts accounts;
    private final JsonMapper json;

    ResumeController(JdbcClient jdbc, StudentAccounts accounts, JsonMapper json) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.json = json;
    }

    @ModelAttribute
    void privateResponses(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, PRIVATE_NO_STORE.getHeaderValue());
    }

    @GetMapping("/facts")
    ResumeDrafts.Facts getFacts(@AuthenticationPrincipal OidcUser user) {
        return facts(accounts.account(user));
    }

    @PutMapping("/facts")
    @Transactional
    ResumeDrafts.Facts putFacts(@AuthenticationPrincipal OidcUser user, @RequestBody ResumeDrafts.Facts input) {
        var facts = ResumeDrafts.confirmedFacts(input);
        UUID owner = accounts.account(user);
        jdbc.sql("""
                INSERT INTO app.resume_facts (account_id, document) VALUES (:owner, CAST(:facts AS jsonb))
                ON CONFLICT (account_id) DO UPDATE SET document = excluded.document, updated_at = now()
                """).param("owner", owner).param("facts", json.writeValueAsString(facts)).update();
        return facts;
    }

    @PostMapping("/preview")
    ResumeDrafts.Preview preview(@AuthenticationPrincipal OidcUser user, @RequestBody PreviewInput input) {
        var requirements = ResumeDrafts.requirements(input.requirements());
        UUID owner = accounts.account(user);
        return ResumeDrafts.generate(owner, listing(input.listingId()), facts(owner), requirements);
    }

    @PostMapping("/approve")
    @Transactional
    Version approve(@AuthenticationPrincipal OidcUser user, @RequestBody ApprovalInput input) {
        if (input.digest() == null || !DIGEST.matcher(input.digest()).matches()) {
            throw ResumeDrafts.invalid("A preview digest is required");
        }
        var requirements = ResumeDrafts.requirements(input.requirements());
        // StudentAccounts' upsert holds the account row lock through approval, serializing this
        // regeneration and insert with PUT /facts and other approvals for the same student.
        UUID owner = accounts.account(user);
        var listing = listing(input.listingId());
        var facts = facts(owner);
        var preview = ResumeDrafts.generate(owner, listing, facts, requirements);
        if (!preview.digest().equals(input.digest())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The preview changed; review a fresh preview before approving");
        }
        if (preview.text().isEmpty()) throw ResumeDrafts.invalid("Confirm at least one fact before approving a resume");

        var inserted = jdbc.sql("""
                INSERT INTO app.resume_versions (account_id, listing_id, listing_title, listing_company, listing_url,
                                                 digest, content, facts_snapshot, evidence_snapshot)
                VALUES (:owner, :listing, :title, :company, :url, :digest, :text,
                        CAST(:facts AS jsonb), CAST(:evidence AS jsonb))
                ON CONFLICT (account_id, digest) DO NOTHING
                RETURNING %s, content, evidence_snapshot::text AS evidence
                """.formatted(SUMMARY_COLUMNS))
                .param("owner", owner).param("listing", listing.id()).param("title", listing.title())
                .param("company", listing.company()).param("url", listing.url()).param("digest", preview.digest())
                .param("text", preview.text().getBytes(UTF_8)).param("facts", json.writeValueAsString(facts))
                .param("evidence", json.writeValueAsString(preview.evidence())).query((rs, row) -> version(rs)).optional();
        return inserted.orElseGet(() -> jdbc.sql("""
                SELECT %s, content, evidence_snapshot::text AS evidence FROM app.resume_versions
                WHERE account_id = :owner AND digest = :digest
                """.formatted(SUMMARY_COLUMNS)).param("owner", owner).param("digest", preview.digest())
                .query((rs, row) -> version(rs)).single());
    }

    @GetMapping("/versions")
    List<Summary> versions(@AuthenticationPrincipal OidcUser user, @RequestParam(defaultValue = "50") int limit,
                           @RequestParam(defaultValue = "0") int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw ResumeDrafts.invalid("Invalid history pagination");
        return jdbc.sql("""
                SELECT %s FROM app.resume_versions WHERE account_id = :owner
                ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset
                """.formatted(SUMMARY_COLUMNS)).param("owner", accounts.account(user))
                .param("limit", limit).param("offset", offset).query((rs, row) -> summary(rs)).list();
    }

    @GetMapping("/versions/{id}")
    Version version(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id) {
        return jdbc.sql("""
                SELECT %s, content, evidence_snapshot::text AS evidence FROM app.resume_versions
                WHERE id = :id AND account_id = :owner
                """.formatted(SUMMARY_COLUMNS)).param("id", id).param("owner", accounts.account(user))
                .query((rs, row) -> version(rs)).optional().orElseThrow(ResumeController::notFound);
    }

    @GetMapping("/versions/{id}/export")
    ResponseEntity<byte[]> export(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id) {
        byte[] content = jdbc.sql("SELECT content FROM app.resume_versions WHERE id = :id AND account_id = :owner")
                .param("id", id).param("owner", accounts.account(user)).query((rs, row) -> rs.getBytes("content"))
                .optional().orElseThrow(ResumeController::notFound);
        return ResponseEntity.ok().contentType(new MediaType("text", "plain", UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("resume-" + id + ".txt").build().toString())
                .body(content);
    }

    private ResumeDrafts.Facts facts(UUID owner) {
        return jdbc.sql("SELECT document::text FROM app.resume_facts WHERE account_id = :owner").param("owner", owner)
                .query(String.class).optional().map(value -> json.readValue(value, ResumeDrafts.Facts.class))
                .orElseGet(ResumeDrafts::emptyFacts);
    }

    private ResumeDrafts.Listing listing(UUID id) {
        if (id == null) throw ResumeDrafts.invalid("A listing ID is required");
        // Do not fetch or read job descriptions. Only shared-catalogue metadata is used.
        return jdbc.sql("""
                SELECT l.title, c.name AS company, l.canonical_url AS url FROM catalogue.listings l
                JOIN catalogue.companies c ON c.id = l.company_id WHERE l.id = :id
                """).param("id", id).query((rs, row) -> new ResumeDrafts.Listing(id, rs.getString("title"),
                rs.getString("company"), Links.http(rs.getString("url"))))
                .optional().filter(listing -> listing.url() != null).orElseThrow(ResumeController::notFound);
    }

    private static Summary summary(ResultSet rs) throws SQLException {
        var listing = new ResumeDrafts.Listing(rs.getObject("listing_id", UUID.class), rs.getString("listing_title"),
                rs.getString("listing_company"), rs.getString("listing_url"));
        return new Summary(rs.getObject("id", UUID.class), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                listing, rs.getString("digest"));
    }

    private Version version(ResultSet rs) throws SQLException {
        var summary = summary(rs);
        return new Version(summary.id(), summary.createdAt(), summary.listing(), new String(rs.getBytes("content"), UTF_8),
                summary.digest(), json.readValue(rs.getString("evidence"), EVIDENCE_TYPE));
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    record PreviewInput(UUID listingId, List<String> requirements) {}
    record ApprovalInput(UUID listingId, List<String> requirements, String digest) {}
    record Summary(UUID id, Instant createdAt, ResumeDrafts.Listing listing, String digest) {}
    record Version(UUID id, Instant createdAt, ResumeDrafts.Listing listing, String text, String digest,
                   List<ResumeDrafts.Evidence> evidence) {}
}

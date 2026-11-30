package dev.internradar.web;

import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Owner-only context for a catalogue listing. Extraction has no access to its captured description. */
@RestController
@RequestMapping("/api/listings/{listingId}/context")
class ListingContextController {
    private static final CacheControl PRIVATE_NO_STORE = CacheControl.noStore().cachePrivate();
    private final JdbcClient jdbc;
    private final StudentAccounts accounts;
    private final JsonMapper json;

    ListingContextController(JdbcClient jdbc, StudentAccounts accounts, JsonMapper json) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.json = json;
    }

    @ModelAttribute
    void privateResponses(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, PRIVATE_NO_STORE.getHeaderValue());
    }

    @GetMapping
    ListingContext get(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId) {
        UUID owner = accounts.account(user);
        requireListing(listingId);
        return jdbc.sql("""
                SELECT document::text FROM app.listing_contexts WHERE account_id = :owner AND listing_id = :listing
                """).param("owner", owner).param("listing", listingId).query(String.class).optional()
                .map(document -> json.readValue(document, ListingContext.class)).orElse(ListingContext.EMPTY);
    }

    @PutMapping
    ListingContext put(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId,
                       @RequestBody ListingContext input) {
        var context = ListingContext.confirmed(input);
        UUID owner = accounts.account(user);
        requireListing(listingId);
        jdbc.sql("""
                INSERT INTO app.listing_contexts (account_id, listing_id, document)
                VALUES (:owner, :listing, CAST(:document AS jsonb))
                ON CONFLICT (account_id, listing_id) DO UPDATE SET document = excluded.document, updated_at = now()
                """).param("owner", owner).param("listing", listingId)
                .param("document", json.writeValueAsString(context)).update();
        return context;
    }

    @PostMapping("/extract")
    ListingContext extract(@AuthenticationPrincipal OidcUser user, @PathVariable UUID listingId,
                           @RequestBody Paste input) {
        accounts.account(user);
        requireListing(listingId);
        return ListingContext.extract(input.text());
    }

    private void requireListing(UUID listingId) {
        if (jdbc.sql("SELECT canonical_url FROM catalogue.listings WHERE id = :listing")
                .param("listing", listingId).query(String.class).optional().map(Links::http).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    record Paste(String text) {}
}

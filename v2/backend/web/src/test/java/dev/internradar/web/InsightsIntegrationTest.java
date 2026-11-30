package dev.internradar.web;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Deadlines, funding, sources and suggestions against a migrated database as internradar_web. Seeding uses the
 * research role, so the seeded scenario is skipped unless INTERNRADAR_PROFILE_IT_RESEARCH_PASSWORD is set. Research
 * cannot delete listings, so seeded rows use per-run unique names and are retired afterwards.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INTERNRADAR_PROFILE_IT_JDBC_URL", matches = ".+")
class InsightsIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> SOURCE_FIELDS = Set.of("id", "name", "kind", "category", "origin", "enabled",
            "company", "websiteUrl", "boardUrl", "health", "lastSuccessAt", "lastState", "lastError", "lastAttemptAt",
            "activeListings", "internshipListings", "fundingMentions", "lastSuccessfulWindow", "completedAt");
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"));
        properties.add("spring.datasource.username", () -> "internradar_web");
        properties.add("spring.datasource.password", () -> System.getenv("INTERNRADAR_PROFILE_IT_DB_PASSWORD"));
    }

    @Test
    void newEndpointsRequireSignInAndValidateSuggestions() throws Exception {
        for (String path : List.of("/api/deadlines", "/api/funding", "/api/sources", "/api/suggestions?field=roles")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        var student = browser("insights-" + UUID.randomUUID());
        mvc.perform(get("/api/suggestions?field=skills").session(student.session())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/suggestions").session(student.session())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/suggestions").param("field", "roles").param("q", "x".repeat(81))
                .session(student.session())).andExpect(status().isBadRequest());
        var pending = json(get("/api/deadlines").session(student.session()));
        assertThat(pending.path("items").isArray()).isTrue();
        assertThat(pending.path("upcomingCount").asInt()).isZero();
        var roles = json(get("/api/suggestions?field=roles").session(student.session())).path("suggestions");
        assertThat(roles.size()).isBetween(1, Suggestions.LIMIT);
        assertThat(roles.get(0).path("origin").asString()).isEqualTo("curated");
        var locations = json(get("/api/suggestions?field=locations&q=bangalore").session(student.session()));
        assertThat(locations.path("suggestions").get(0).path("value").asString()).isEqualTo("Bengaluru");
        var sources = json(get("/api/sources").session(student.session()));
        for (JsonNode source : sources.path("sources")) {
            assertThat(fields(source)).isEqualTo(SOURCE_FIELDS);
            assertThat(source.path("health").asString()).isIn("healthy", "degraded", "failing", "pending", "disabled");
        }
        assertThat(sources.path("platforms").size()).isPositive();
    }

    @Test
    void deadlinesFundingSourcesAndSuggestionsReflectSeededCatalogue() throws Exception {
        var researchPassword = System.getenv("INTERNRADAR_PROFILE_IT_RESEARCH_PASSWORD");
        assumeTrue(researchPassword != null && !researchPassword.isBlank(), "research role password not set");
        var run = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        var role = "zq" + run;
        var other = "yv" + run;
        var town = "Wombatpur" + run;
        var seeded = new ArrayList<UUID>();
        var now = Instant.now();
        try (var research = DriverManager.getConnection(System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"),
                "internradar_research", researchPassword)) {
            var company = uuid(research, "INSERT INTO catalogue.companies (slug, name, website_url) VALUES (?, ?, ?) RETURNING id",
                    "it-ins-" + run, "Insight " + run, "https://insight-" + run + ".example.test");
            // Disabled, so the scheduler never polls this fake board.
            var source = uuid(research, """
                    INSERT INTO catalogue.sources (source_key, kind, endpoint_url, board_slug, company_id, enabled)
                    VALUES (?, 'greenhouse', ?, ?, ?, false) RETURNING id
                    """, "greenhouse:it-" + run, "https://boards-api.greenhouse.io/v1/boards/it-" + run + "/jobs",
                    "it-" + run, company);
            var upcoming = listing(research, seeded, company, run, role + " Developer Intern", "Pune, India",
                    now.plus(Duration.ofDays(2)));
            var unknown = listing(research, seeded, company, run, role + " Engineer", "Bangalore", null);
            var expired = listing(research, seeded, company, run, role + " Developer Intern", "Noida",
                    now.minus(Duration.ofDays(2)));
            var savedByOther = listing(research, seeded, company, run, other + " Analyst", town + " / Bangalore",
                    now.plus(Duration.ofDays(5)));
            listing(research, seeded, company, run, "Senior " + role + " Developer Intern - Pune", "Pune", null);
            update(research, "INSERT INTO catalogue.sightings (source_id, external_id, listing_id) VALUES (?, ?, ?)",
                    source, "it-" + run, upcoming);

            var linked = uuid(research, """
                    INSERT INTO catalogue.funding_events (company, company_norm, round, amount_text, amount_usd, sectors,
                        headline, article_url, published_at)
                    VALUES (?, ?, 'Series A', '$10M', 10000000, ARRAY['ai'], ?, ?, ?) RETURNING id
                    """, "insight " + run, "insight " + run, "Insight " + run + " raises $10M",
                    "https://news.example.test/" + run + "/insight", Timestamp.from(now.minus(Duration.ofDays(1))));
            var entrackr = uuid(research, "SELECT id FROM catalogue.sources WHERE source_key = 'funding_feed:entrackr'");
            update(research, """
                    INSERT INTO catalogue.funding_mentions (event_id, feed_source_id, article_url, headline, published_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, linked, entrackr, "https://entrackr.example.test/" + run, "Insight " + run + " funding",
                    Timestamp.from(now.minus(Duration.ofDays(1))));
            var boardOnly = uuid(research, """
                    INSERT INTO catalogue.funding_events (company, company_norm, headline, article_url, published_at,
                        board_kind, board_slug, board_checked_at)
                    VALUES (?, ?, ?, ?, ?, 'lever', ?, now()) RETURNING id
                    """, "Nobody " + run + " Labs", "nobody " + run, "Nobody " + run + " raises seed",
                    "https://news.example.test/" + run + "/nobody", Timestamp.from(now.minus(Duration.ofDays(2))),
                    "nobody-" + run);
            var fundedOnly = uuid(research, """
                    INSERT INTO catalogue.funding_events (company, company_norm, headline, article_url, published_at)
                    VALUES (?, ?, ?, ?, ?) RETURNING id
                    """, "Ghost " + run, "ghost " + run, "Ghost " + run + " raises seed",
                    "https://news.example.test/" + run + "/ghost", Timestamp.from(now.minus(Duration.ofDays(3))));
            try {
                var first = browser("deadline-a-" + run);
                var second = browser("deadline-b-" + run);
                complete(first, role, "India");
                complete(second, other.toUpperCase() + "nomatch", "Pune");
                mvc.perform(put("/api/saves/" + savedByOther).session(second.session())
                        .header(second.header(), second.token())).andExpect(status().isNoContent());

                // Deadlines: the first student's matches only; the second student's save stays private.
                var firstDeadlines = json(get("/api/deadlines").session(first.session()));
                var firstIds = ids(firstDeadlines);
                assertThat(firstIds).contains(upcoming.toString(), expired.toString())
                        .doesNotContain(unknown.toString(), savedByOther.toString());
                // The senior listing no longer matches this early-career profile.
                assertThat(firstDeadlines.path("unknownCount").asInt()).isEqualTo(1);
                assertThat(firstDeadlines.path("upcomingCount").asInt()).isGreaterThanOrEqualTo(1);
                assertThat(firstDeadlines.path("expiredCount").asInt()).isGreaterThanOrEqualTo(1);
                var items = firstDeadlines.path("items");
                assertThat(items.get(items.size() - 1).path("group").asString()).isEqualTo("expired");
                var soon = item(firstDeadlines, upcoming);
                assertThat(soon.path("group").asString()).isEqualTo("within_3");
                assertThat(soon.path("daysRemaining").asInt()).isEqualTo(2);
                assertThat(soon.path("closesAt").isString()).isTrue();
                assertThat(soon.path("sources").toString()).isEqualTo("[\"greenhouse\"]");
                assertThat(soon.path("saved").asBoolean()).isFalse();
                assertThat(item(firstDeadlines, expired).path("daysRemaining").asInt()).isNegative();

                var secondDeadlines = json(get("/api/deadlines").session(second.session()));
                assertThat(ids(secondDeadlines)).containsExactly(savedByOther.toString());
                var saved = item(secondDeadlines, savedByOther);
                assertThat(saved.path("group").asString()).isEqualTo("within_7");
                assertThat(saved.path("daysRemaining").asInt()).isEqualTo(5);
                assertThat(saved.path("saved").asBoolean()).isTrue();
                assertThat(secondDeadlines.path("unknownCount").asInt()).isZero();

                // Feed and saves items carry closesAt and sources too.
                var feed = json(get("/api/recommendations").session(first.session()));
                assertThat(item(feed, upcoming).path("sources").toString()).isEqualTo("[\"greenhouse\"]");
                assertThat(item(feed, unknown).path("closesAt").isNull()).isTrue();
                assertThat(item(json(get("/api/saves").session(second.session())), savedByOther)
                        .path("closesAt").isString()).isTrue();

                // Funding: hiring tiers from linked listings, a verified board, or nothing.
                var funding = json(get("/api/funding").session(first.session())).path("events");
                var insight = event(funding, linked);
                assertThat(insight.path("amountUsd").asLong()).isEqualTo(10_000_000L);
                assertThat(insight.path("sectors").toString()).isEqualTo("[\"ai\"]");
                assertThat(insight.path("mentions").get(0).path("feed").asString()).isEqualTo("Entrackr");
                var hiring = insight.path("hiring");
                assertThat(hiring.path("status").asString()).isEqualTo("internships");
                assertThat(hiring.path("openRoles").asInt()).isEqualTo(1); // only the live, observed posting is evidence
                assertThat(hiring.path("internships").asInt()).isEqualTo(1);
                assertThat(hiring.path("roles").get(0).path("internship").asBoolean()).isTrue();
                // The company's only board is disabled, so it is not a verified board; the website is used instead.
                assertThat(hiring.path("boardKind").isNull()).isTrue();
                assertThat(hiring.path("careersUrl").asString()).isEqualTo("https://insight-" + run + ".example.test");
                var nobody = event(funding, boardOnly).path("hiring");
                assertThat(nobody.path("status").asString()).isEqualTo("board_verified");
                assertThat(nobody.path("careersUrl").asString()).isEqualTo("https://jobs.lever.co/nobody-" + run);
                assertThat(nobody.path("checkedAt").isString()).isTrue();
                var ghost = event(funding, fundedOnly).path("hiring");
                assertThat(ghost.path("status").asString()).isEqualTo("funded");
                assertThat(ghost.path("careersUrl").isNull()).isTrue();
                assertThat(ghost.path("roles").size()).isZero();

                // Sources: public shape only, with the seeded disabled board and its listing counts.
                var sourcesBody = mvc.perform(get("/api/sources").session(first.session())).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
                assertThat(sourcesBody).doesNotContain("shared@example.test", "endpointUrl", "endpoint_url",
                        "boards-api.greenhouse.io", "internal://");
                var sources = JSON.readTree(sourcesBody);
                JsonNode mine = null;
                for (JsonNode node : sources.path("sources")) {
                    assertThat(fields(node)).isEqualTo(SOURCE_FIELDS);
                    if (node.path("id").asString().equals(source.toString())) mine = node;
                }
                assertThat(mine).isNotNull();
                assertThat(mine.path("health").asString()).isEqualTo("disabled");
                assertThat(mine.path("boardUrl").asString()).isEqualTo("https://job-boards.greenhouse.io/it-" + run);
                assertThat(mine.path("activeListings").asInt()).isEqualTo(1);
                assertThat(mine.path("internshipListings").asInt()).isEqualTo(1);
                JsonNode greenhouse = null;
                for (JsonNode node : sources.path("platforms")) {
                    if (node.path("slug").asString().equals("greenhouse")) greenhouse = node;
                }
                assertThat(greenhouse).isNotNull();
                assertThat(greenhouse.path("sourceKind").asString()).isEqualTo("greenhouse");

                // Suggestions: a catalogue role phrase seen twice, and a split, canonicalized location.
                var roleSuggestions = json(get("/api/suggestions").param("field", "roles").param("q", role)
                        .session(first.session())).path("suggestions");
                assertThat(roleSuggestions.get(0).path("value").asString()).isEqualToIgnoringCase(role + " Developer Intern");
                assertThat(roleSuggestions.get(0).path("origin").asString()).isEqualTo("catalogue");
                assertThat(roleSuggestions.get(0).path("count").asInt()).isEqualTo(2);
                var placeSuggestions = json(get("/api/suggestions").param("field", "locations").param("q", "wombatpur")
                        .session(first.session())).path("suggestions");
                assertThat(placeSuggestions.toString()).contains(town);
            } finally {
                update(research, "UPDATE catalogue.listings SET active = false WHERE id = ANY (?)",
                        research.createArrayOf("uuid", seeded.toArray()));
            }
        }
    }

    private UUID listing(Connection research, List<UUID> seeded, UUID company, String run, String title,
                         String location, Instant closesAt) throws SQLException {
        var id = uuid(research, """
                INSERT INTO catalogue.listings (company_id, canonical_url, title, location, posted_at, closes_at)
                VALUES (?, ?, ?, ?, now(), ?) RETURNING id
                """, company, "https://jobs.example.test/insights/" + run + "/" + seeded.size(), title, location,
                closesAt == null ? null : Timestamp.from(closesAt));
        seeded.add(id);
        return id;
    }

    private static UUID uuid(Connection connection, String sql, Object... params) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) statement.setObject(i + 1, params[i]);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject(1, UUID.class);
            }
        }
    }

    private static void update(Connection connection, String sql, Object... params) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) statement.setObject(i + 1, params[i]);
            statement.executeUpdate();
        }
    }

    private void complete(Browser browser, String role, String location) throws Exception {
        mvc.perform(put("/api/profile").session(browser.session()).header(browser.header(), browser.token())
                .contentType("application/json").content("""
                        {"roles":["%s"],"locations":["%s"],"remote":false,"graduationYear":2028}
                        """.formatted(role, location))).andExpect(status().isOk());
    }

    private JsonNode json(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return JSON.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private static List<String> ids(JsonNode response) {
        var ids = new ArrayList<String>();
        response.path("items").forEach(item -> ids.add(item.path("id").asString()));
        return ids;
    }

    private static JsonNode item(JsonNode response, UUID id) {
        for (JsonNode item : response.path("items")) if (item.path("id").asString().equals(id.toString())) return item;
        throw new AssertionError("missing item " + id);
    }

    private static JsonNode event(JsonNode events, UUID id) {
        for (JsonNode event : events) if (event.path("id").asString().equals(id.toString())) return event;
        throw new AssertionError("missing funding event " + id);
    }

    private static Set<String> fields(JsonNode node) {
        var names = new HashSet<String>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    private Browser browser(String subject) throws Exception {
        var result = mvc.perform(get("/api/csrf").with(oidcLogin().idToken(token -> token.subject(subject)
                .issuer("https://accounts.google.com").claim("email", "shared@example.test")
                .claim("email_verified", true)))).andExpect(status().isOk()).andReturn();
        var csrf = JSON.readTree(result.getResponse().getContentAsString());
        return new Browser((MockHttpSession) result.getRequest().getSession(false),
                csrf.path("headerName").asString(), csrf.path("token").asString());
    }

    private record Browser(MockHttpSession session, String header, String token) {}
}

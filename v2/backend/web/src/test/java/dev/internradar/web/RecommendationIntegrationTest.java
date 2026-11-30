package dev.internradar.web;

import java.sql.DriverManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
 * Runs against a migrated database as internradar_web. Seeding catalogue listings needs the research role, so the
 * recommendation scenario is skipped unless INTERNRADAR_PROFILE_IT_RESEARCH_PASSWORD is also set.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INTERNRADAR_PROFILE_IT_JDBC_URL", matches = ".+")
class RecommendationIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"));
        properties.add("spring.datasource.username", () -> "internradar_web");
        properties.add("spring.datasource.password", () -> System.getenv("INTERNRADAR_PROFILE_IT_DB_PASSWORD"));
    }

    @Test
    void saveEndpointsRequireSignInCsrfAndAnExistingListing() throws Exception {
        var student = browser("saves-" + UUID.randomUUID());
        var unknown = UUID.randomUUID();
        mvc.perform(get("/api/recommendations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/saves")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/listings/" + unknown + "/details")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/listings/" + unknown + "/details").session(student.session()))
                .andExpect(status().isNotFound());
        // A signed-out mutation fails the CSRF check before authentication.
        mvc.perform(put("/api/saves/" + unknown)).andExpect(status().isForbidden());
        mvc.perform(put("/api/saves/" + unknown).session(student.session())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/saves/" + unknown).session(student.session())).andExpect(status().isForbidden());
        mvc.perform(put("/api/saves/" + unknown).session(student.session()).header(student.header(), student.token()))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/saves/" + unknown).session(student.session()).header(student.header(), student.token()))
                .andExpect(status().isNoContent());
        var feed = read(mvc.perform(get("/api/recommendations").session(student.session()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(feed.path("personalized").asBoolean()).isFalse();
        assertThat(feed.path("catalogueSize").isInt()).isTrue();
        for (JsonNode item : feed.path("items")) {
            assertThat(item.path("eligibility").asString()).isEqualTo("not_specified");
            assertThat(item.has("description")).isFalse();
        }
    }

    @Test
    void studentsWithDifferentRolesGetDifferentResultsAndPrivateSaves() throws Exception {
        var researchPassword = System.getenv("INTERNRADAR_PROFILE_IT_RESEARCH_PASSWORD");
        assumeTrue(researchPassword != null && !researchPassword.isBlank(), "research role password not set");
        var run = UUID.randomUUID().toString().substring(0, 8);
        var seeded = new ArrayList<UUID>();
        try (var research = DriverManager.getConnection(System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"),
                "internradar_research", researchPassword)) {
            UUID company;
            try (var insert = research.prepareStatement(
                    "INSERT INTO catalogue.companies (slug, name) VALUES (?, ?) RETURNING id")) {
                insert.setString(1, "it-" + run);
                insert.setString(2, "Integration " + run);
                try (var rows = insert.executeQuery()) {
                    rows.next();
                    company = rows.getObject(1, UUID.class);
                }
            }
            var now = Timestamp.from(Instant.now());
            for (String title : List.of("Quokkascript Developer Intern", "Wombatdb Engineer Intern",
                    "Unrelated Sales Intern", "Quokkascript Developer")) {
                try (var insert = research.prepareStatement("""
                        INSERT INTO catalogue.listings (company_id, canonical_url, title, location, posted_at, closes_at, description)
                        VALUES (?, ?, ?, 'Bengaluru, India', ?, now() + interval '3 days',
                                '<h2>Eligibility</h2><p>source-only marker</p><img src=x>') RETURNING id
                        """)) {
                    insert.setObject(1, company);
                    insert.setString(2, "https://jobs.example.test/" + run + "/" + seeded.size());
                    insert.setString(3, title);
                    insert.setTimestamp(4, now);
                    try (var rows = insert.executeQuery()) {
                        rows.next();
                        seeded.add(rows.getObject(1, UUID.class));
                    }
                }
            }
            UUID quokka = seeded.get(0), wombat = seeded.get(1), unrelated = seeded.get(2), quokkaJob = seeded.get(3);
            try {
                var first = browser("quokka-" + run);
                var second = browser("wombat-" + run);
                complete(first, "Quokkascript", "internships");
                complete(second, "Wombatdb", "any");

                String pay = "INR 30,000–40,000 per month";
                try (var sight = research.prepareStatement("""
                        INSERT INTO catalogue.sightings (source_id, external_id, listing_id, source_url,
                                                        consecutive_misses, compensation)
                        SELECT id, ?, ?, ?, ?, CAST(? AS jsonb)
                        FROM catalogue.sources WHERE source_key = ?
                        """)) {
                    var observed = List.of(List.of("ashby:sarvam", pay, "0"),
                            List.of("lever:cred", "INR 20,000 per month", "2"),
                            List.of("ashby:ema", pay, "0"));
                    for (var row : observed) {
                        sight.setString(1, run);
                        sight.setObject(2, quokka);
                        sight.setString(3, "https://jobs.example.test/" + run + "/0");
                        sight.setInt(4, Integer.parseInt(row.get(2)));
                        sight.setString(5, JSON.writeValueAsString(List.of(row.get(1))));
                        sight.setString(6, row.get(0));
                        assertThat(sight.executeUpdate()).isEqualTo(1);
                    }
                }
                var firstFeed = feed(first);
                var secondFeed = feed(second);
                assertThat(firstFeed.path("personalized").asBoolean()).isTrue();
                assertThat(firstFeed.path("items").get(0).path("id").asString()).isEqualTo(quokka.toString());
                assertThat(secondFeed.path("items").get(0).path("id").asString()).isEqualTo(wombat.toString());
                assertThat(ids(firstFeed)).doesNotContain(wombat.toString(), unrelated.toString(), quokkaJob.toString());
                assertThat(ids(secondFeed)).doesNotContain(quokka.toString(), unrelated.toString());
                assertThat(ids(deadlines(first))).contains(quokka.toString()).doesNotContain(quokkaJob.toString());
                mvc.perform(put("/api/saves/" + quokkaJob).session(first.session()).header(first.header(), first.token()))
                        .andExpect(status().isNoContent());
                assertThat(ids(saves(first))).containsExactly(quokkaJob.toString());
                assertThat(ids(deadlines(first))).contains(quokkaJob.toString());
                assertThat(ids(feed(first))).doesNotContain(quokkaJob.toString());
                mvc.perform(delete("/api/saves/" + quokkaJob).session(first.session()).header(first.header(), first.token()))
                        .andExpect(status().isNoContent());
                var top = firstFeed.path("items").get(0);
                assertThat(top.path("internship").asBoolean()).isTrue();
                assertThat(top.path("active").asBoolean()).isTrue();
                assertThat(top.path("compensation").asString()).isEqualTo(pay);
                assertThat(secondFeed.path("items").get(0).path("compensation").isNull()).isTrue();
                var detailsUrl = "/api/listings/" + quokka + "/details";
                var details = mvc.perform(get(detailsUrl).session(first.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$.id").value(quokka.toString()))
                        .andExpect(jsonPath("$.url").value("https://jobs.example.test/" + run + "/0"))
                        .andExpect(jsonPath("$.active").value(true))
                        .andExpect(jsonPath("$.closesAt").isNotEmpty())
                        .andReturn().getResponse().getContentAsString();
                assertThat(details).doesNotContain("source-only marker", "<img");
                assertThat(read(details).path("contextAvailability").asString()).isEqualTo("captured_not_displayed");
                var contextUrl = "/api/listings/" + quokka + "/context";
                var extracted = mvc.perform(post(contextUrl + "/extract").session(first.session())
                        .header(first.header(), first.token()).contentType("application/json")
                        .content(JSON.writeValueAsString(java.util.Map.of("text", "Requirements:\n- Private fixture skill\nPreferred qualifications:\n- Optional fixture skill"))))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.requiredQualifications[0]").value("Private fixture skill"))
                        .andReturn().getResponse().getContentAsString();
                mvc.perform(get(contextUrl).session(first.session())).andExpect(jsonPath("$.requiredQualifications").isEmpty());
                mvc.perform(put(contextUrl).session(first.session()).header(first.header(), first.token())
                        .contentType("application/json").content(extracted)).andExpect(status().isOk());
                mvc.perform(get(contextUrl).session(first.session()))
                        .andExpect(jsonPath("$.requiredQualifications[0]").value("Private fixture skill"));
                mvc.perform(get(contextUrl).session(second.session())).andExpect(jsonPath("$.requiredQualifications").isEmpty());
                var sections = read(details);
                for (String section : List.of("overview", "responsibilities", "requiredQualifications",
                        "preferredQualifications", "eligibility")) {
                    assertThat(sections.path(section).isArray()).isTrue();
                    assertThat(sections.path(section).size()).isZero();
                }
                var evidence = read(mvc.perform(get("/api/listings/" + quokka + "/evidence").session(first.session()))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                assertThat(evidence.size()).isEqualTo(3);
                for (var sight : evidence) {
                    String sourcePay = sight.path("observedActive").asBoolean() ? pay : "INR 20,000 per month";
                    assertThat(sight.path("compensation")).isEqualTo(JSON.valueToTree(List.of(sourcePay)));
                }
                try (var change = research.prepareStatement("""
                        UPDATE catalogue.sightings SET consecutive_misses = 0
                        WHERE listing_id = ? AND consecutive_misses = 2
                        """)) {
                    change.setObject(1, quokka);
                    assertThat(change.executeUpdate()).isEqualTo(1);
                }
                assertThat(feed(first).path("items").get(0).path("compensation").isNull()).isTrue();
                assertThat(top.path("eligibility").asString()).isEqualTo("not_specified");
                assertThat(top.path("reasons").toString()).contains("Matches Quokkascript", "Internship", "Bangalore");

                for (int i = 0; i < 2; i++) {
                    mvc.perform(put("/api/saves/" + quokka).session(first.session()).header(first.header(), first.token()))
                            .andExpect(status().isNoContent());
                }
                assertThat(feed(first).path("items").get(0).path("saved").asBoolean()).isTrue();
                assertThat(ids(saves(first))).containsExactly(quokka.toString());
                assertThat(ids(saves(second))).isEmpty();
                assertThat(ids(read(mvc.perform(get("/api/saves/page").session(second.session()))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()))).isEmpty();
                assertThat(ids(read(mvc.perform(get("/api/saves/page").session(first.session()))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())))
                        .containsExactly(quokka.toString());
                assertThat(ids(read(mvc.perform(get("/api/browse").param("q", "Quokkascript")
                        .param("internships", "true").session(second.session())).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString()))).containsExactly(quokka.toString());


                // The second student's delete is scoped to their own account, so it is a no-op here.
                mvc.perform(delete("/api/saves/" + quokka).session(second.session()).header(second.header(), second.token()))
                        .andExpect(status().isNoContent());
                assertThat(ids(saves(first))).containsExactly(quokka.toString());

                try (var retire = research.prepareStatement("UPDATE catalogue.listings SET active = false WHERE id = ?")) {
                    retire.setObject(1, quokka);
                    retire.executeUpdate();
                }
                mvc.perform(get(detailsUrl).session(first.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$.active").value(false));
                var saved = saves(first).path("items");
                assertThat(saved.size()).isEqualTo(1);
                assertThat(saved.get(0).path("active").asBoolean()).isFalse();
                assertThat(ids(feed(first))).doesNotContain(quokka.toString());

                mvc.perform(delete("/api/saves/" + quokka).session(first.session()).header(first.header(), first.token()))
                        .andExpect(status().isNoContent());
                assertThat(ids(saves(first))).isEmpty();
            } finally {
                // Research cannot delete listings; retire the seeded ones instead.
                try (var retire = research.prepareStatement(
                        "UPDATE catalogue.listings SET active = false WHERE id = ANY (?)")) {
                    retire.setArray(1, research.createArrayOf("uuid", seeded.toArray()));
                    retire.executeUpdate();
                }
            }
        }
    }

    private void complete(Browser browser, String role, String employment) throws Exception {
        mvc.perform(put("/api/profile").session(browser.session()).header(browser.header(), browser.token())
                .contentType("application/json").content("""
                        {"roles":["%s"],"locations":["Bangalore"],"remote":false,"graduationYear":2028,
                         "employmentPreference":"%s"}
                        """.formatted(role, employment))).andExpect(status().isOk());
    }

    private JsonNode deadlines(Browser browser) throws Exception {
        return read(mvc.perform(get("/api/deadlines").session(browser.session())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode feed(Browser browser) throws Exception {
        return read(mvc.perform(get("/api/recommendations").session(browser.session())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode saves(Browser browser) throws Exception {
        return read(mvc.perform(get("/api/saves").session(browser.session())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static List<String> ids(JsonNode response) {
        var ids = new ArrayList<String>();
        response.path("items").forEach(item -> ids.add(item.path("id").asString()));
        return ids;
    }

    private static JsonNode read(String body) {
        return JSON.readTree(body);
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

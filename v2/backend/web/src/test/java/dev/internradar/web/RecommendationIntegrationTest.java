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
                        INSERT INTO catalogue.listings (company_id, canonical_url, title, location, posted_at, closes_at)
                        VALUES (?, ?, ?, 'Bengaluru, India', ?, now() + interval '3 days') RETURNING id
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

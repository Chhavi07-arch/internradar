package dev.internradar.web;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INTERNRADAR_PROFILE_IT_JDBC_URL", matches = ".+")
class ResumeIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String BASE = "/api/resume";
    private static final String FACTS = """
            {"education":["Diplôme d’ingénieur"],"skills":["Go","Java"],"projects":["Écrit un compilateur"],"experience":[]}
            """;
    private static final String UPDATED = """
            {"education":[],"skills":["Rust"],"projects":[],"experience":[]}
            """;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"));
        properties.add("spring.datasource.username", () -> "internradar_web");
        properties.add("spring.datasource.password", () -> System.getenv("INTERNRADAR_PROFILE_IT_DB_PASSWORD"));
    }

    @Test
    void requiresAuthenticationCsrfValidFactsAndAKnownListing() throws Exception {
        var student = browser("resume-auth-" + UUID.randomUUID());
        mvc.perform(get(BASE + "/facts")).andExpect(status().isUnauthorized());
        mvc.perform(put(BASE + "/facts").session(student.session()).contentType(MediaType.APPLICATION_JSON).content(FACTS))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/approve").session(student.session()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        request(student, put(BASE + "/facts"), "{}").andExpect(status().isBadRequest());
        request(student, post(BASE + "/preview"), "{}").andExpect(status().isBadRequest());
        request(student, post(BASE + "/preview"), """
                {"listingId":"%s","requirements":[]}
                """.formatted(UUID.randomUUID())).andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }

    @Test
    void approvalIsPrivateStaleSafeAppendOnlyAndExportsExactPreviewBytes() throws Exception {
        var researchPassword = System.getenv("INTERNRADAR_PROFILE_IT_RESEARCH_PASSWORD");
        assumeTrue(researchPassword != null && !researchPassword.isBlank(), "research role password not set");
        UUID run = UUID.randomUUID();
        String firstSubject = "resume-first-" + run;
        String secondSubject = "resume-second-" + run;
        try (var research = DriverManager.getConnection(System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"),
                    "internradar_research", researchPassword);
                var web = DriverManager.getConnection(System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"),
                    "internradar_web", System.getenv("INTERNRADAR_PROFILE_IT_DB_PASSWORD"))) {
            try (var seed = research.prepareStatement("""
                    INSERT INTO catalogue.companies (id, slug, name) VALUES (?, ?, 'Example Company');
                    INSERT INTO catalogue.listings (id, company_id, canonical_url, title, description)
                    VALUES (?, ?, ?, 'Backend internship', 'Restricted source-only marker');
                    """)) {
                seed.setObject(1, run);
                seed.setString(2, "resume-it-" + run);
                seed.setObject(3, run);
                seed.setObject(4, run);
                seed.setString(5, "https://jobs.example.test/" + run);
                seed.execute();
            }
            try {
                var first = browser(firstSubject);
                var second = browser(secondSubject);
                request(first, put(BASE + "/facts"), FACTS).andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")));
                mvc.perform(get(BASE + "/facts").session(second.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$.education").isEmpty()).andExpect(jsonPath("$.skills").isEmpty());
                var preview = read(request(first, post(BASE + "/preview"), """
                        {"listingId":"%s","requirements":["Java","5 years of Java","C++"]}
                        """.formatted(run)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.listing.title").value("Backend internship"))
                        .andExpect(jsonPath("$.evidence[0].status").value("supported"))
                        .andExpect(jsonPath("$.evidence[1].status").value("needs_clarification"))
                        .andExpect(jsonPath("$.evidence[2].status").value("not_found")));
                String draftText = preview.path("text").asString();
                assertThat(draftText).contains("Diplôme d’ingénieur", "Skills\n- Java\n- Go", "Écrit un compilateur")
                        .doesNotContain("5 years", "C++", "Restricted source-only marker", "Backend internship");
                String approval = """
                        {"listingId":"%s","requirements":["Java","5 years of Java","C++"],"digest":"%s"}
                        """.formatted(run, preview.path("digest").asString());
                request(second, post(BASE + "/approve"), approval).andExpect(status().isConflict());
                request(first, post(BASE + "/approve"), approval.replace("C++", "Rust")).andExpect(status().isConflict());
                var saved = read(request(first, post(BASE + "/approve"), approval).andExpect(status().isOk()));
                String id = saved.path("id").asString();
                assertThat(saved.path("text").asString()).isEqualTo(draftText);
                assertThat(saved.path("evidence")).isEqualTo(preview.path("evidence"));
                request(first, post(BASE + "/approve"), approval).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));

                request(first, put(BASE + "/facts"), UPDATED).andExpect(status().isOk());
                request(first, post(BASE + "/approve"), approval).andExpect(status().isConflict());
                try (var update = research.prepareStatement("UPDATE catalogue.listings SET title = 'Renamed' WHERE id = ?")) {
                    update.setObject(1, run);
                    update.executeUpdate();
                }
                try (var snapshot = web.prepareStatement("SELECT facts_snapshot::text, content FROM app.resume_versions WHERE id = ?")) {
                    snapshot.setObject(1, UUID.fromString(id));
                    try (var rows = snapshot.executeQuery()) {
                        assertThat(rows.next()).isTrue();
                        assertThat(JSON.readTree(rows.getString(1))).isEqualTo(JSON.readTree(FACTS));
                        assertThat(rows.getBytes(2)).isEqualTo(draftText.getBytes(UTF_8));
                    }
                }
                try (var edit = web.prepareStatement("UPDATE app.resume_versions SET content = content WHERE id = ?")) {
                    edit.setObject(1, UUID.fromString(id));
                    assertThatThrownBy(edit::executeUpdate).isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo("42501"));
                }
                mvc.perform(get(BASE + "/versions").session(first.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id))
                        .andExpect(jsonPath("$[0].text").doesNotExist());
                mvc.perform(get(BASE + "/versions").session(second.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$").isEmpty());
                mvc.perform(get(BASE + "/versions/" + id).session(second.session())).andExpect(status().isNotFound());
                mvc.perform(get(BASE + "/versions/" + id + "/export").session(second.session())).andExpect(status().isNotFound());
                var old = read(mvc.perform(get(BASE + "/versions/" + id).session(first.session())).andExpect(status().isOk()));
                assertThat(old).isEqualTo(saved);
                mvc.perform(get(BASE + "/versions/" + id + "/export").session(first.session())).andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                        .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("attachment")))
                        .andExpect(content().contentType(new MediaType("text", "plain", UTF_8)))
                        .andExpect(content().bytes(draftText.getBytes(UTF_8)));
            } finally {
                try (var cleanup = web.prepareStatement("DELETE FROM app.accounts WHERE subject IN (?, ?)")) {
                    cleanup.setString(1, firstSubject);
                    cleanup.setString(2, secondSubject);
                    cleanup.executeUpdate();
                }
                // The research role cannot delete listings, so the uniquely named fixture remains in the test database.
            }
        }
    }

    private ResultActions request(Browser browser, MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.session(browser.session()).header(browser.header(), browser.token())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static JsonNode read(ResultActions actions) throws Exception {
        return JSON.readTree(actions.andReturn().getResponse().getContentAsByteArray());
    }

    private Browser browser(String subject) throws Exception {
        var result = mvc.perform(get("/api/csrf").with(oidcLogin().idToken(token -> token.subject(subject)
                .issuer("https://accounts.google.com").claim("email", "resume-shared@example.test")
                .claim("email_verified", true)))).andExpect(status().isOk()).andReturn();
        var csrf = JSON.readTree(result.getResponse().getContentAsByteArray());
        return new Browser((MockHttpSession) result.getRequest().getSession(false), csrf.path("headerName").asString(), csrf.path("token").asString());
    }

    private record Browser(MockHttpSession session, String header, String token) {}
}

package dev.internradar.web;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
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

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INTERNRADAR_PROFILE_IT_JDBC_URL", matches = ".+")
class StudioIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"));
        properties.add("spring.datasource.username", () -> "internradar_web");
        properties.add("spring.datasource.password", () -> System.getenv("INTERNRADAR_PROFILE_IT_DB_PASSWORD"));
    }

    @Test
    void approvalRequiresTheExactLastReviewedDraftAndExportsImmutableOwnerAndJobScopedPdf() throws Exception {
        String researchPassword = System.getenv("INTERNRADAR_PROFILE_IT_RESEARCH_PASSWORD");
        assumeTrue(researchPassword != null && !researchPassword.isBlank(), "research role password not set");
        UUID listing = UUID.randomUUID();
        UUID otherListing = UUID.randomUUID();
        String path = "/api/listings/" + listing + "/studio";
        String firstSubject = "studio-first-" + listing;
        String secondSubject = "studio-second-" + listing;
        try (var research = DriverManager.getConnection(System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"),
                     "internradar_research", researchPassword);
             var web = DriverManager.getConnection(System.getenv("INTERNRADAR_PROFILE_IT_JDBC_URL"),
                     "internradar_web", System.getenv("INTERNRADAR_PROFILE_IT_DB_PASSWORD"))) {
            try (var seed = research.prepareStatement("""
                    INSERT INTO catalogue.companies (id, slug, name) VALUES (?, ?, 'Example Company');
                    INSERT INTO catalogue.listings (id, company_id, canonical_url, title, description)
                    VALUES (?, ?, ?, 'Backend internship', 'Capture-only Java'), (?, ?, ?, 'Another internship', '');
                    """)) {
                seed.setObject(1, listing);
                seed.setString(2, "studio-it-" + listing);
                seed.setObject(3, listing);
                seed.setObject(4, listing);
                seed.setString(5, "https://jobs.example.test/" + listing);
                seed.setObject(6, otherListing);
                seed.setObject(7, listing);
                seed.setString(8, "https://jobs.example.test/" + otherListing);
                seed.execute();
            }
            try {
                var first = browser(firstSubject);
                var second = browser(secondSubject);
                var lines = List.of("Diplôme d’ingénieur — Café", "", "- Étude revue");
                mvc.perform(get(path)).andExpect(status().isUnauthorized());
                mvc.perform(put(path + "/draft").session(first.session()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}" )).andExpect(status().isForbidden());
                request(first, "{}", post(path + "/suggest")).andExpect(status().isOk())
                        .andExpect(jsonPath("$.lines").isEmpty()).andExpect(jsonPath("$.evidence").isEmpty());
                request(first, """
                        {"githubUrl":null,"linkedInUrl":null,"resumeLinks":[],"projects":[
                          {"repository":"student/research","url":"https://github.com/student/research","fork":false,
                           "contribution":"Wrote research notes\\nEvaluated a classifier with Python","technologies":["Python"]},
                          {"repository":"student/web","url":"https://github.com/student/web","fork":false,
                           "contribution":"Documented design choices\\nBuilt a form with React","technologies":["React"]}]}
                        """, put("/api/profile/portfolio")).andExpect(status().isOk());
                for (var role : List.of(Map.entry(listing, "Python"), Map.entry(otherListing, "React"))) {
                    String rolePath = "/api/listings/" + role.getKey();
                    request(first, new ListingContext(List.of(), List.of(), List.of(role.getValue(), "Kubernetes"),
                            List.of(), List.of()), put(rolePath + "/context")).andExpect(status().isOk());
                    var suggestions = read(request(first, "{}", post(rolePath + "/studio/suggest")).andExpect(status().isOk()));
                    String expectedRepo = role.getValue().equals("Python") ? "student/research" : "student/web";
                    assertThat(suggestions.path("rewrites").size()).isEqualTo(1);
                    assertThat(suggestions.path("rewrites").get(0).path("repository").asString()).isEqualTo(expectedRepo);
                    assertThat(suggestions.path("lines").toString()).contains(role.getValue()).doesNotContain("Kubernetes");
                    request(second, "{}", post(rolePath + "/studio/suggest")).andExpect(status().isOk())
                            .andExpect(jsonPath("$.projects").isEmpty());
                }
                var draft = read(request(first, Map.of("lines", lines), put(path + "/draft")).andExpect(status().isOk()));
                var approval = Map.of("lines", lines, "digest", draft.path("digest").asString());
                request(second, approval, post(path + "/snapshots")).andExpect(status().isConflict());
                request(first, Map.of("lines", List.of("Edited"), "digest", draft.path("digest").asString()),
                        post(path + "/snapshots")).andExpect(status().isConflict());
                request(first, """
                        {"education":[],"skills":["Java"],"projects":[],"experience":[]}
                        """, put("/api/resume/facts")).andExpect(status().isOk());
                request(first, approval, post(path + "/snapshots")).andExpect(status().isConflict());
                var confirmed = read(request(first, Map.of("lines", lines), put(path + "/draft")).andExpect(status().isOk()));
                assertThat(confirmed.path("digest")).isNotEqualTo(draft.path("digest"));
                var approvedRequest = Map.of("lines", lines, "digest", confirmed.path("digest").asString());
                var snapshot = read(request(first, approvedRequest, post(path + "/snapshots")).andExpect(status().isOk()));
                String id = snapshot.path("id").asString();
                assertThat(snapshot.path("lines")).isEqualTo(JSON.valueToTree(lines));
                request(first, approvedRequest, post(path + "/snapshots")).andExpect(status().isOk())
                        .andExpect(jsonPath("$.id").value(id));
                String download = path + "/snapshots/" + id + "/pdf";
                var firstDownload = mvc.perform(get(download).session(first.session())).andExpect(status().isOk())
                        .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                        .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("attachment")))
                        .andReturn().getResponse().getContentAsByteArray();
                try (var doc = Loader.loadPDF(firstDownload)) {
                    assertThat(new PDFTextStripper().getText(doc).lines().filter(line -> !line.isBlank()).toList())
                            .containsExactly(lines.getFirst(), lines.getLast());
                }
                try (var row = web.prepareStatement("SELECT pdf FROM app.studio_snapshots WHERE id = ?")) {
                    row.setObject(1, UUID.fromString(id));
                    try (var result = row.executeQuery()) {
                        assertThat(result.next()).isTrue();
                        assertThat(result.getBytes(1)).isEqualTo(firstDownload);
                    }
                }
                try (var update = web.prepareStatement("UPDATE app.studio_snapshots SET pdf = pdf WHERE id = ?")) {
                    update.setObject(1, UUID.fromString(id));
                    assertThatThrownBy(update::executeUpdate).isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo("42501"));
                }
                request(first, Map.of("lines", List.of("New edit")), put(path + "/draft")).andExpect(status().isOk());
                mvc.perform(get(download).session(first.session())).andExpect(status().isOk())
                        .andExpect(content().bytes(firstDownload));
                mvc.perform(get(download).session(second.session())).andExpect(status().isNotFound());
                mvc.perform(get("/api/listings/" + otherListing + "/studio/snapshots/" + id + "/pdf")
                        .session(first.session())).andExpect(status().isNotFound());
                mvc.perform(get(path).session(first.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$.draft.lines[0]").value("New edit")).andExpect(jsonPath("$.history[0].id").value(id));
                mvc.perform(get(path).session(second.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$.draft").isEmpty()).andExpect(jsonPath("$.history").isEmpty());
                mvc.perform(get("/api/studio/history").session(first.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$[0].listingId").value(listing.toString()))
                        .andExpect(jsonPath("$[0].title").value("Backend internship"));
                mvc.perform(get("/api/studio/history").session(second.session())).andExpect(status().isOk())
                        .andExpect(jsonPath("$").isEmpty());
            } finally {
                try (var cleanup = web.prepareStatement("DELETE FROM app.accounts WHERE subject IN (?, ?)")) {
                    cleanup.setString(1, firstSubject);
                    cleanup.setString(2, secondSubject);
                    cleanup.executeUpdate();
                }
            }
        }
    }

    private ResultActions request(Browser browser, Object input, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.session(browser.session()).header(browser.header(), browser.token())
                .contentType(MediaType.APPLICATION_JSON).content(input instanceof String s ? s : JSON.writeValueAsString(input)));
    }

    private static JsonNode read(ResultActions actions) throws Exception {
        return JSON.readTree(actions.andReturn().getResponse().getContentAsByteArray());
    }

    private Browser browser(String subject) throws Exception {
        var result = mvc.perform(get("/api/csrf").with(oidcLogin().idToken(token -> token.subject(subject)
                .issuer("https://accounts.google.com").claim("email", "studio-shared@example.test")
                .claim("email_verified", true)))).andExpect(status().isOk()).andReturn();
        var csrf = JSON.readTree(result.getResponse().getContentAsByteArray());
        return new Browser((MockHttpSession) result.getRequest().getSession(false), csrf.path("headerName").asString(), csrf.path("token").asString());
    }

    private record Browser(MockHttpSession session, String header, String token) {}
}

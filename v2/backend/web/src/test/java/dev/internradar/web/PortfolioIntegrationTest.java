package dev.internradar.web;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Requires a disposable integration-test database already migrated through V10. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INTERNRADAR_PORTFOLIO_IT_JDBC_URL", matches = ".+")
class PortfolioIntegrationTest {
    private static final String PATH = "/api/profile/portfolio";
    private static final String EMPTY = """
            {"githubUrl":null,"linkedInUrl":null,"resumeLinks":[],"projects":[]}
            """;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("INTERNRADAR_PORTFOLIO_IT_JDBC_URL"));
        properties.add("spring.datasource.username", () -> "internradar_web");
        properties.add("spring.datasource.password", () -> System.getenv("INTERNRADAR_PORTFOLIO_IT_DB_PASSWORD"));
    }

    @Test
    void twoVerifiedSubjectsWithTheSameEmailHaveIndependentPortfolios() throws Exception {
        var first = student();
        var second = student();
        mvc.perform(get(PATH).with(first)).andExpect(status().isOk()).andExpect(content().json(EMPTY));
        String confirmed = """
                {"githubUrl":"https://github.com/octocat","linkedInUrl":null,
                 "resumeLinks":["https://example.test/resume.pdf"],
                 "projects":[{"repository":"octocat/project","url":"https://github.com/octocat/project",
                   "fork":true,"contribution":"Wrote tests","technologies":["Java"]}]}
                """;
        mvc.perform(put(PATH).with(first).with(csrf()).contentType("application/json").content(confirmed))
                .andExpect(status().isOk()).andExpect(content().json(confirmed));
        mvc.perform(get(PATH).with(second)).andExpect(status().isOk()).andExpect(content().json(EMPTY));
        mvc.perform(put(PATH).with(second).with(csrf()).contentType("application/json").content(EMPTY))
                .andExpect(status().isOk()).andExpect(content().json(EMPTY));
        mvc.perform(put(PATH).with(first).with(csrf()).contentType("application/json")
                        .content(confirmed.replace("https://example.test/resume.pdf", "javascript:alert(1)")))
                .andExpect(status().isBadRequest());
        mvc.perform(get(PATH).with(first)).andExpect(status().isOk()).andExpect(content().json(confirmed));
        mvc.perform(put(PATH).with(first).with(csrf()).contentType("application/json").content(EMPTY))
                .andExpect(status().isOk()).andExpect(content().json(EMPTY));
        mvc.perform(get(PATH).with(first)).andExpect(status().isOk()).andExpect(content().json(EMPTY));
    }

    private static RequestPostProcessor student() {
        var subject = "portfolio-student-" + UUID.randomUUID();
        return oidcLogin().idToken(token -> token.subject(subject).issuer("https://accounts.google.com")
                .claim("email", "shared-portfolio@example.test").claim("email_verified", true));
    }
}

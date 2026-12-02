package dev.internradar.web;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "internradar.google.client-id=", "internradar.google.client-secret="
})
@AutoConfigureMockMvc
class PortfolioControllerTest {
    private static final String PATH = "/api/profile/portfolio";
    private static final String PREVIEW_BODY = """
            {"githubUrl":"https://github.com/octocat"}
            """;
    @Autowired MockMvc mvc;
    @MockitoBean JdbcClient jdbc;
    @MockitoBean StudentAccounts accounts;
    @MockitoBean PortfolioStore store;
    @MockitoBean PortfolioGitHub github;

    @Test
    void loginAndCsrfProtectPrivateRoutes() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(PATH).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH + "/github").with(csrf()).contentType("application/json").content(PREVIEW_BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(PATH).with(verified()).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(PATH + "/github").with(verified()).contentType("application/json").content(PREVIEW_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(post(PATH + "/github").with(oidcLogin()).with(csrf()).contentType("application/json").content(PREVIEW_BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(accounts, store, github);
    }

    @Test
    void getAndPutUseVerifiedAccountAndReturnTheContract() throws Exception {
        var owner = UUID.randomUUID();
        when(accounts.account(any())).thenReturn(owner);
        when(store.get(owner)).thenReturn(Portfolio.EMPTY);
        when(store.put(any(), any())).thenAnswer(call -> Portfolio.checked(call.getArgument(1)));
        mvc.perform(get(PATH).with(verified())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().json("""
                        {"githubUrl":null,"linkedInUrl":null,"resumeLinks":[],"projects":[]}
                        """));
        mvc.perform(put(PATH).with(verified()).with(csrf()).contentType("application/json").content("""
                {"githubUrl":"https://www.github.com/octocat/", "linkedInUrl":"https://www.linkedin.com/in/octo/?trk=share",
                 "resumeLinks":["https://example.test/resume.pdf"],"projects":[{"repository":"octocat/project", "fork":true,
                  "url":"https://github.com/octocat/project", "contribution":"Wrote tests", "technologies":["Java"]}]}
                """)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("private")))
                .andExpect(jsonPath("$.githubUrl").value("https://github.com/octocat"))
                .andExpect(jsonPath("$.linkedInUrl").value("https://www.linkedin.com/in/octo"))
                .andExpect(jsonPath("$.resumeLinks[0]").value("https://example.test/resume.pdf"))
                .andExpect(jsonPath("$.projects[0].repository").value("octocat/project"))
                .andExpect(jsonPath("$.projects[0].fork").value(true))
                .andExpect(jsonPath("$.projects[0].contribution").value("Wrote tests"))
                .andExpect(jsonPath("$.projects[0].technologies[0]").value("Java"));
        verify(store).get(owner);
        verify(store).put(eq(owner), any(Portfolio.class));
        verifyNoInteractions(github);
    }

    @Test
    void previewReturnsMetadataWithoutReadingOrWritingThePortfolio() throws Exception {
        when(github.repositories("https://github.com/octocat")).thenReturn(new PortfolioGitHub.Result(List.of(
                new PortfolioGitHub.Repository("octocat/project", "https://github.com/octocat/project", false,
                        null, List.of("java"), null))));
        mvc.perform(post(PATH + "/github").with(verified()).with(csrf()).contentType("application/json").content(PREVIEW_BODY))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().json("""
                        {"repositories":[{"repository":"octocat/project","url":"https://github.com/octocat/project",
                        "fork":false,"description":null,"topics":["java"],"language":null}]}
                        """));
        verifyNoInteractions(accounts, store);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor verified() {
        return oidcLogin().idToken(token -> token.issuer("https://accounts.google.com")
                .claim("email", "student@example.test").claim("email_verified", true));
    }
}

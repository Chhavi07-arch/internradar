package dev.internradar.web;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/profile/portfolio")
class PortfolioController {
    private static final CacheControl PRIVATE_NO_STORE = CacheControl.noStore().cachePrivate();
    private final StudentAccounts accounts;
    private final PortfolioStore portfolios;
    private final PortfolioGitHub github;

    PortfolioController(StudentAccounts accounts, PortfolioStore portfolios, PortfolioGitHub github) {
        this.accounts = accounts;
        this.portfolios = portfolios;
        this.github = github;
    }

    @ModelAttribute
    void privateResponses(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, PRIVATE_NO_STORE.getHeaderValue());
    }

    @GetMapping
    Portfolio get(@AuthenticationPrincipal OidcUser user) {
        return portfolios.get(accounts.account(user));
    }

    @PutMapping
    Portfolio put(@AuthenticationPrincipal OidcUser user, @RequestBody Portfolio input) {
        return portfolios.put(accounts.account(user), input);
    }

    @PostMapping("/github")
    PortfolioGitHub.Result github(@AuthenticationPrincipal OidcUser user, @RequestBody GitHubInput input) {
        // A preview does not need an account upsert; the verified OIDC session is enough.
        if (user == null || !Boolean.TRUE.equals(user.getEmailVerified())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return github.repositories(input.githubUrl);
    }

    record GitHubInput(String githubUrl) {}
}

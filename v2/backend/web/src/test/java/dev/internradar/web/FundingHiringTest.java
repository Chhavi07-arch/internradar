package dev.internradar.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FundingHiringTest {
    private static final Instant CHECKED = Instant.parse("2026-11-28T12:00:00Z");

    @Test
    void hiringTiersComeOnlyFromListingsAndVerifiedBoards() {
        var funded = InsightsController.hiring(null, null, null, null, List.of());
        assertThat(funded.status()).isEqualTo("funded");
        assertThat(funded.careersUrl()).isNull();
        assertThat(funded.boardKind()).isNull();

        var website = InsightsController.hiring(null, null, null, "https://acme.example", List.of());
        assertThat(website.status()).isEqualTo("funded");
        assertThat(website.careersUrl()).isEqualTo("https://acme.example");
        assertThat(InsightsController.hiring(null, null, null, "javascript:alert(1)", List.of()).careersUrl()).isNull();

        var board = InsightsController.hiring("ashby", "acme", CHECKED, "https://acme.example", List.of());
        assertThat(board.status()).isEqualTo("board_verified");
        assertThat(board.careersUrl()).isEqualTo("https://jobs.ashbyhq.com/acme");
        assertThat(board.checkedAt()).isEqualTo(CHECKED);
        assertThat(InsightsController.hiring("greenhouse", "acme", null, null, List.of()).careersUrl())
                .isEqualTo("https://job-boards.greenhouse.io/acme");
        assertThat(InsightsController.hiring("lever", "acme", null, null, List.of()).careersUrl())
                .isEqualTo("https://jobs.lever.co/acme");

        var open = InsightsController.hiring("lever", "acme", null, null, List.of(role("Backend Engineer", false)));
        assertThat(open.status()).isEqualTo("open_roles");
        assertThat(open.openRoles()).isEqualTo(1);
        assertThat(open.internships()).isZero();

        var roles = new java.util.ArrayList<InsightsController.Role>();
        for (int i = 0; i < 6; i++) roles.add(role("Engineer " + i, false));
        roles.add(role("Backend Intern", true));
        var interns = InsightsController.hiring(null, null, null, null, roles);
        assertThat(interns.status()).isEqualTo("internships");
        assertThat(interns.openRoles()).isEqualTo(7);
        assertThat(interns.internships()).isEqualTo(1);
        assertThat(interns.roles()).hasSize(5);
        assertThat(interns.roles().getFirst().title()).isEqualTo("Backend Intern");
    }

    @Test
    void linksAreHttpOnly() {
        assertThat(Links.http("https://x.example/a")).isEqualTo("https://x.example/a");
        assertThat(Links.http("ftp://x.example")).isNull();
        assertThat(Links.http("internal://funding-board-verification")).isNull();
        assertThat(Links.origin("https://entrackr.com/rss")).isEqualTo("https://entrackr.com");
        assertThat(Links.host("https://www.inc42.com/feed/")).isEqualTo("inc42.com");
        assertThat(Links.board("workday", "acme")).isNull();
        assertThat(Links.board("ashby", "../x")).isNull();
    }

    private static InsightsController.Role role(String title, boolean internship) {
        return new InsightsController.Role(UUID.randomUUID(), title, "Bengaluru", "https://jobs.example/" + title,
                internship);
    }
}

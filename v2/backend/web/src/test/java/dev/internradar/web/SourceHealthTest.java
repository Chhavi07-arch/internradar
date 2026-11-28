package dev.internradar.web;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SourceHealthTest {
    private static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

    @Test
    void classifiesBoardHealthAgainstTwoHourlyIntervals() {
        assertThat(health("company_board", false, ago(10), "succeeded", 1, null)).isEqualTo("disabled");
        assertThat(health("company_board", true, null, null, null, null)).isEqualTo("pending");
        assertThat(health("company_board", true, ago(10), "failed", 4, null)).isEqualTo("failing");
        assertThat(health("company_board", true, ago(30), "succeeded", 1, null)).isEqualTo("healthy");
        assertThat(health("company_board", true, ago(120), "succeeded", 2, null)).isEqualTo("healthy");
        assertThat(health("company_board", true, ago(121), "succeeded", 1, null)).isEqualTo("degraded");
    }

    @Test
    void inFlightTasksAreDegradedOnlyWhenRetryingOrOverdue() {
        assertThat(health("company_board", true, ago(40), "pending", 1, NOW.plusSeconds(60))).isEqualTo("healthy");
        assertThat(health("company_board", true, ago(40), "running", 2, NOW)).isEqualTo("degraded");
        assertThat(health("company_board", true, ago(40), "pending", 1, NOW.minus(Duration.ofMinutes(16))))
                .isEqualTo("degraded");
        assertThat(health("company_board", true, null, "pending", 1, NOW.minus(Duration.ofMinutes(5))))
                .isEqualTo("pending");
        assertThat(health("company_board", true, ago(600), "running", 1, NOW)).isEqualTo("degraded");
    }

    @Test
    void fundingSourcesUseTwelveHourIntervals() {
        assertThat(health("funding_feed", true, ago(23 * 60), "succeeded", 1, null)).isEqualTo("healthy");
        assertThat(health("funding_verifier", true, ago(25 * 60), "succeeded", 1, null)).isEqualTo("degraded");
        assertThat(SourceHealth.interval("funding_feed")).isEqualTo(Duration.ofHours(12));
        assertThat(SourceHealth.interval("company_board")).isEqualTo(Duration.ofHours(1));
    }

    private static Instant ago(int minutes) {
        return NOW.minus(Duration.ofMinutes(minutes));
    }

    private static String health(String category, boolean enabled, Instant lastSuccess, String state, Integer attempt,
                                 Instant nextRunAt) {
        return SourceHealth.classify(new SourceHealth.Status(category, enabled, lastSuccess, state, attempt, nextRunAt), NOW);
    }
}

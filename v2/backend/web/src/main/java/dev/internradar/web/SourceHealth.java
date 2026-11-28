package dev.internradar.web;

import java.time.Duration;
import java.time.Instant;

/** Pure classification of a source's public health from its latest scheduled task. */
final class SourceHealth {
    /** A due task still pending or running this long after its due time is overdue. */
    static final Duration OVERDUE_GRACE = Duration.ofMinutes(15);

    private SourceHealth() {}

    record Status(String category, boolean enabled, Instant lastSuccessAt, String lastState, Integer lastAttempt,
                  Instant nextRunAt) {}

    /** Company boards are polled hourly at most; funding feeds and the verifier twice a day. */
    static Duration interval(String category) {
        return "company_board".equals(category) ? Duration.ofHours(1) : Duration.ofHours(12);
    }

    /**
     * disabled when switched off; pending before any task exists; failing when the latest task failed; degraded
     * while retrying (attempt &gt; 1) or when a pending/running task is overdue; healthy when the last success is
     * within two intervals; pending when the first run is still in flight; degraded otherwise (stale success).
     * A fresh pending/running window after a recent success stays healthy, so sources do not flap between polls.
     */
    static String classify(Status status, Instant now) {
        if (!status.enabled()) return "disabled";
        var state = status.lastState();
        if (state == null) return "pending";
        if ("failed".equals(state)) return "failing";
        boolean inFlight = "pending".equals(state) || "running".equals(state);
        if (inFlight && status.lastAttempt() != null && status.lastAttempt() > 1) return "degraded";
        if (inFlight && status.nextRunAt() != null && status.nextRunAt().plus(OVERDUE_GRACE).isBefore(now)) {
            return "degraded";
        }
        var fresh = status.lastSuccessAt() != null
                && !status.lastSuccessAt().isBefore(now.minus(interval(status.category()).multipliedBy(2)));
        if (fresh && ("succeeded".equals(state) || inFlight)) return "healthy";
        if (inFlight && status.lastSuccessAt() == null) return "pending";
        return "degraded";
    }
}

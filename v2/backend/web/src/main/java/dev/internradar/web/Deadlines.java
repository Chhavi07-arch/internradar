package dev.internradar.web;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Pure deadline grouping. Calendar days are counted in Asia/Kolkata because this product targets students in
 * India: "today" means the student's local date there, not UTC. A deadline is only ever an explicit closes_at;
 * it is never inferred from posting age.
 */
final class Deadlines {
    static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    /** Expired deadlines stay visible for this long, then drop out. */
    static final Duration EXPIRED_WINDOW = Duration.ofDays(30);

    private Deadlines() {}

    enum Group {
        TODAY("today"), WITHIN_3("within_3"), WITHIN_7("within_7"), WITHIN_14("within_14"), LATER("later"),
        EXPIRED("expired");

        final String value;

        Group(String value) {
            this.value = value;
        }
    }

    record Placement(Group group, int daysRemaining) {}

    /**
     * Places a deadline relative to {@code now}, or returns null when it expired more than 30 days ago.
     * daysRemaining is the number of Asia/Kolkata calendar days from today to the deadline's date (today = 0,
     * negative once that date has passed). A deadline that already passed earlier today is expired with
     * daysRemaining 0, since the listing can no longer be applied to.
     */
    static Placement place(Instant closesAt, Instant now) {
        return place(closesAt, null, now);
    }

    static Placement place(Instant closesAt, LocalDate closesOn, Instant now) {
        if (closesAt == null) return null;
        int days = (int) ChronoUnit.DAYS.between(today(now), closesOn != null ? closesOn : LocalDate.ofInstant(closesAt, ZONE));
        if (!closesAt.isAfter(now)) {
            return closesAt.isBefore(now.minus(EXPIRED_WINDOW)) ? null : new Placement(Group.EXPIRED, days);
        }
        Group group;
        if (days <= 0) group = Group.TODAY;
        else if (days <= 3) group = Group.WITHIN_3;
        else if (days <= 7) group = Group.WITHIN_7;
        else if (days <= 14) group = Group.WITHIN_14;
        else group = Group.LATER;
        return new Placement(group, days);
    }

    static LocalDate today(Instant now) {
        return LocalDate.ofInstant(now, ZONE);
    }
}

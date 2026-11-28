package dev.internradar.web;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static dev.internradar.web.Deadlines.Group.*;
import static org.assertj.core.api.Assertions.assertThat;

class DeadlinesTest {
    // 17:30 on 28 November in Asia/Kolkata (UTC+05:30).
    private static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

    @Test
    void groupsByAsiaKolkataCalendarDate() {
        assertPlaced("2026-11-28T18:00:00Z", TODAY, 0); // 23:30 IST on the 28th
        assertPlaced("2026-11-28T18:31:00Z", WITHIN_3, 1); // 00:01 IST on the 29th, still the 28th in UTC
        assertPlaced("2026-12-01T18:29:00Z", WITHIN_3, 3);
        assertPlaced("2026-12-01T18:30:00Z", WITHIN_7, 4); // midnight IST starts 2 December
        assertPlaced("2026-12-05T10:00:00Z", WITHIN_7, 7);
        assertPlaced("2026-12-06T10:00:00Z", WITHIN_14, 8);
        assertPlaced("2026-12-12T10:00:00Z", WITHIN_14, 14);
        assertPlaced("2026-12-13T10:00:00Z", LATER, 15);
    }

    @Test
    void todayFollowsTheIndianDateNotUtc() {
        var earlyMorningIst = Instant.parse("2026-11-28T19:00:00Z"); // 00:30 IST on the 29th
        var placement = Deadlines.place(Instant.parse("2026-11-29T10:00:00Z"), earlyMorningIst);
        assertThat(placement.group()).isEqualTo(TODAY);
        assertThat(placement.daysRemaining()).isZero();
        assertThat(Deadlines.today(earlyMorningIst)).hasToString("2026-11-29");
    }

    @Test
    void expiredDeadlinesStayForThirtyDaysWithNegativeDays() {
        assertPlaced("2026-11-28T10:00:00Z", EXPIRED, 0); // passed earlier today
        assertPlaced("2026-11-20T12:00:00Z", EXPIRED, -8);
        assertPlaced("2026-10-29T12:00:00Z", EXPIRED, -30);
        assertThat(Deadlines.place(Instant.parse("2026-10-29T11:59:59Z"), NOW)).isNull();
        assertThat(Deadlines.place(NOW, NOW).group()).isEqualTo(EXPIRED);
    }

    @Test
    void unknownDeadlinesAreNeverPlaced() {
        assertThat(Deadlines.place(null, NOW)).isNull();
    }

    private static void assertPlaced(String closesAt, Deadlines.Group group, int days) {
        var placement = Deadlines.place(Instant.parse(closesAt), NOW);
        assertThat(placement.group()).as(closesAt).isEqualTo(group);
        assertThat(placement.daysRemaining()).as(closesAt).isEqualTo(days);
    }
}

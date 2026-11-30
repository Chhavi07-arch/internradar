package dev.internradar.research;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One open role from a company board. The URL is supplied by the board, never fetched. Description
 * is nullable, untrusted text or HTML. {@code closesAt} is the application deadline when published.
 */
public record Posting(String externalId, String title, String location, String canonicalUrl,
                      String description, Instant postedAt, Instant closesAt,
                      boolean internshipHint, boolean remote, LocalDate closesOn, boolean deadlineReported,
                      List<String> compensation) {
    public Posting {
        compensation = List.copyOf(compensation);
    }

    public Posting(String externalId, String title, String location, String canonicalUrl,
                   String description, Instant postedAt, Instant closesAt, boolean internshipHint, boolean remote,
                   LocalDate closesOn, boolean deadlineReported) {
        this(externalId, title, location, canonicalUrl, description, postedAt, closesAt, internshipHint, remote,
                closesOn, deadlineReported, List.of());
    }

    public Posting(String externalId, String title, String location, String canonicalUrl,
                   String description, Instant postedAt, Instant closesAt, boolean internshipHint, boolean remote) {
        this(externalId, title, location, canonicalUrl, description, postedAt, closesAt,
                internshipHint, remote, null, closesAt != null);
    }
}

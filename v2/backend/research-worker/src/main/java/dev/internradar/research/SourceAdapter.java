package dev.internradar.research;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

/** Reads one complete company-board snapshot from a fixed public ATS host. */
public interface SourceAdapter {
    Pattern BOARD_SLUG = Pattern.compile("[a-z0-9][a-z0-9_-]{0,127}");

    String kind();

    /**
     * Returns an immutable list, possibly empty, only after validating the entire response. Invalid
     * slugs throw {@link IllegalArgumentException} before any I/O; non-200 responses throw
     * {@link HttpStatusException}; malformed snapshots throw {@link InvalidSnapshotException};
     * interruption restores the interrupt flag and throws {@link java.io.InterruptedIOException}.
     */
    List<Posting> fetch(SourceRef source) throws IOException;

    static String requireSlug(String slug, String kind) {
        if (slug == null || !BOARD_SLUG.matcher(slug).matches()) {
            throw new IllegalArgumentException("Invalid " + kind + " board slug");
        }
        return slug;
    }
}

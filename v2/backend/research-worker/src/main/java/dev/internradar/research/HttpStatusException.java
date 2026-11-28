package dev.internradar.research;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

/** A non-200 response from a public source. Redirects are surfaced, never followed implicitly. */
public final class HttpStatusException extends IOException {
    private final int statusCode;
    private final Optional<Duration> retryAfter;
    private final Optional<String> location;

    HttpStatusException(int statusCode, Optional<Duration> retryAfter, Optional<String> location) {
        super("Source returned HTTP " + statusCode);
        this.statusCode = statusCode;
        this.retryAfter = retryAfter;
        this.location = location;
    }

    public int statusCode() { return statusCode; }

    public boolean retryable() {
        return statusCode == 408 || statusCode == 429 || (statusCode >= 500 && statusCode < 600);
    }

    /** Suggested delay when supplied by the source; callers cap it to their retry policy. */
    public Optional<Duration> retryAfter() { return retryAfter; }

    /** Raw Location header of a redirect response, if any. Never trusted without validation. */
    public Optional<String> location() { return location; }
}

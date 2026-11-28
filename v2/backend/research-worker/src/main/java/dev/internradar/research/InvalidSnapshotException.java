package dev.internradar.research;

import java.io.IOException;

/** A response that cannot be trusted as a complete snapshot. Never treated as an empty result. */
public final class InvalidSnapshotException extends IOException {
    InvalidSnapshotException(String message) {
        super(message);
    }

    InvalidSnapshotException(String message, Throwable cause) {
        super(message, cause);
    }
}

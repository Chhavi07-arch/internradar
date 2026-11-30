package dev.internradar.research;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Strict JSON field readers shared by the ATS adapters; any malformed field rejects the whole snapshot. */
final class SnapshotJson {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                    DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private final String source;

    SnapshotJson(String source) {
        this.source = source;
    }

    JsonNode read(byte[] body) throws InvalidSnapshotException {
        try {
            return JSON.readTree(body);
        } catch (JacksonException e) {
            throw new InvalidSnapshotException("Invalid " + source + " JSON", e);
        }
    }

    InvalidSnapshotException invalid(String message) {
        return new InvalidSnapshotException("Invalid " + source + " snapshot: " + message);
    }

    InvalidSnapshotException invalidJob(int index, String field) {
        return new InvalidSnapshotException("Invalid " + source + " jobs[" + index + "] field: " + field);
    }

    String optionalText(JsonNode parent, String field, int index) throws InvalidSnapshotException {
        var node = parent.path(field);
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (!node.isTextual() || node.asString().indexOf('\0') >= 0) {
            throw invalidJob(index, field);
        }
        return node.asString();
    }

    String requiredText(JsonNode parent, String field, int index) throws InvalidSnapshotException {
        var value = optionalText(parent, field, index);
        if (value == null || value.isBlank()) {
            throw invalidJob(index, field);
        }
        return value;
    }

    String requiredHttpsUrl(JsonNode parent, String field, int index) throws InvalidSnapshotException {
        var value = requiredText(parent, field, index);
        if (!isHttpsUrl(value)) {
            throw invalidJob(index, field);
        }
        return value;
    }

    boolean optionalBoolean(JsonNode parent, String field, int index, boolean fallback) throws InvalidSnapshotException {
        var node = parent.path(field);
        if (node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        if (!node.isBoolean()) {
            throw invalidJob(index, field);
        }
        return node.booleanValue();
    }

    Instant optionalTimestamp(JsonNode parent, String field, int index) throws InvalidSnapshotException {
        var value = optionalText(parent, field, index);
        if (value == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException e) {
            throw invalidJob(index, field);
        }
    }

    record Deadline(Instant cutoff, LocalDate date) {}

    /** Preserve date precision; use the end of the India calendar day only as an internal cutoff. */
    Deadline optionalDeadline(JsonNode parent, String field, int index) throws InvalidSnapshotException {
        var value = optionalText(parent, field, index);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new Deadline(OffsetDateTime.parse(value).toInstant(), null);
        } catch (DateTimeParseException notTimestamp) {
            try {
                var date = LocalDate.parse(value);
                return new Deadline(date.plusDays(1).atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant(), date);
            } catch (DateTimeParseException e) {
                throw invalidJob(index, field);
            }
        }
    }

    static boolean isHttpsUrl(String value) {
        try {
            var uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

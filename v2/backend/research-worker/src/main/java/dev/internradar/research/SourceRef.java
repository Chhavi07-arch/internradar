package dev.internradar.research;

import java.util.UUID;

/** A catalogue source. For ATS kinds the endpoint URL is informational and never used as a fetch target. */
public record SourceRef(UUID id, String kind, String boardSlug, String endpointUrl) {}

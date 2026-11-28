package dev.internradar.research;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence used by {@link FundingRecorder}; the JDBC implementation runs inside the claim's transaction. */
interface FundingStore {
    record Event(UUID id, String company, String companyNorm, String round, String amountText, Long amountUsd,
                 String leadInvestors, List<String> sectors, boolean tech, UUID companyId,
                 String headline, String articleUrl, Instant publishedAt) {}

    boolean mentionExists(String articleUrl);

    /** The event for this company closest to {@code publishedAt}, within {@code window} either side. */
    Optional<Event> findEvent(String companyNorm, Instant publishedAt, Duration window);

    UUID insertEvent(Event event);

    /** Overwrites round, amounts, lead investors, sectors, tech flag and company link. */
    void updateEvent(Event event);

    void insertMention(UUID eventId, UUID feedSourceId, String articleUrl, String headline, Instant publishedAt);
}

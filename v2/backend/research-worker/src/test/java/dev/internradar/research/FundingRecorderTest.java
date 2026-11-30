package dev.internradar.research;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FundingRecorderTest {
    private static final Instant NOW = Instant.parse("2026-11-18T00:00:00Z");
    private static final UUID ENTRACKR = UUID.randomUUID();
    private static final UUID INC42 = UUID.randomUUID();

    @Test
    void sameRoundFromSeveralOutletsIsOneEvent() {
        var store = new MemoryStore();
        FundingRecorder.record(store, Map.of(), ENTRACKR,
                List.of(item("https://e/1", "Botsync raises $11 Mn to automate factories", 1)), NOW);
        FundingRecorder.record(store, Map.of(), INC42, List.of(item("https://i/2",
                "IvyCap Ventures leads $11 Mn Series B round in robotics company Botsync", 0)), NOW);
        int rerun = FundingRecorder.record(store, Map.of(), ENTRACKR,
                List.of(item("https://e/1", "Botsync raises $11 Mn to automate factories", 1)), NOW);

        assertEquals(0, rerun);
        assertEquals(1, store.events.size());
        var event = store.events.getFirst();
        assertEquals("Series B", event.round()); // filled in by the second outlet
        assertEquals("IvyCap Ventures", event.leadInvestors());
        assertEquals("https://e/1", event.articleUrl());
        assertTrue(event.tech()); // "robotics" in the second report
        assertEquals(List.of("Robotics"), event.sectors());
        assertEquals(2, store.mentions.size()); // rerun did not double count
        assertEquals(List.of(ENTRACKR, INC42), store.mentions.stream().map(Mention::feed).toList());
    }

    @Test
    void aNewRoundMonthsLaterIsANewEvent() {
        var store = new MemoryStore();
        int created = FundingRecorder.record(store, Map.of(), ENTRACKR, List.of(
                item("https://e/1", "Botsync raises $5 Mn in seed round", 200),
                item("https://e/2", "Botsync raises $11 Mn in Series B", 0)), NOW);
        assertEquals(2, created);
        assertEquals(2, store.events.size());
    }

    @Test
    void nearbyReportsWithConflictingRoundAmountOrInvestorStaySeparate() {
        var store = new MemoryStore();
        FundingRecorder.record(store, Map.of(), ENTRACKR, List.of(
                item("https://e/seed", "Acme raises $5 Mn in Seed round led by Alpha Capital", 3),
                item("https://e/series", "Acme raises $5 Mn in Series A led by Alpha Capital", 2),
                item("https://e/amount", "Acme raises $8 Mn in Seed round led by Alpha Capital", 1),
                item("https://e/lead", "Acme raises $5 Mn in Seed round led by Beta Capital", 0)), NOW);
        assertEquals(4, store.events.size());
        assertEquals(4, store.mentions.size());
    }

    @Test
    void missingDateUsesFetchTimeAndLinksKnownCompany() {
        var store = new MemoryStore();
        var company = UUID.randomUUID();
        FundingRecorder.record(store, Map.of("sarvam ai", company), ENTRACKR,
                List.of(new FundingFeedProcessor.FeedItem("Sarvam AI raises $41 Mn led by Lightspeed", "https://e/s", null)), NOW);
        var event = store.events.getFirst();
        assertEquals(NOW, event.publishedAt());
        assertEquals(company, event.companyId());
        assertEquals("sarvam ai", event.companyNorm());
        assertEquals(41_000_000L, event.amountUsd());
        assertNull(store.mentions.getFirst().publishedAt());
    }

    @Test
    void nonFundingHeadlinesAreNotRecorded() {
        var store = new MemoryStore();
        FundingRecorder.record(store, Map.of(), ENTRACKR, List.of(
                item("https://e/1", "Blinkit Brings GTA 6 To 11 Cities Ahead Of Launch", 0),
                item("https://e/2", "Norwest closes $4B fund to back AI", 0)), NOW);
        assertTrue(store.events.isEmpty());
        assertTrue(store.mentions.isEmpty());
    }

    @Test
    void nonTechIsUpgradedButNeverDowngraded() {
        var store = new MemoryStore();
        FundingRecorder.record(store, Map.of(), ENTRACKR, List.of(
                item("https://e/1", "Henfruit raises $15 Mn", 2),
                item("https://e/2", "Henfruit raises $15 Mn to build its D2C app", 1),
                item("https://e/3", "Henfruit raises $15 Mn from Lok Capital", 0)), NOW);
        var event = store.events.getFirst();
        assertTrue(event.tech());
        assertEquals("Lok Capital", event.leadInvestors());
        assertEquals(List.of("Commerce"), event.sectors());
        assertFalse(store.events.size() > 1);
    }

    private static FundingFeedProcessor.FeedItem item(String url, String title, int daysAgo) {
        return new FundingFeedProcessor.FeedItem(title, url, NOW.minus(Duration.ofDays(daysAgo)));
    }

    record Mention(UUID event, UUID feed, String url, String headline, Instant publishedAt) {}

    static final class MemoryStore implements FundingStore {
        final List<Event> events = new ArrayList<>();
        final List<Mention> mentions = new ArrayList<>();

        @Override public boolean mentionExists(String articleUrl) {
            return mentions.stream().anyMatch(m -> m.url().equals(articleUrl));
        }

        @Override public List<Event> findEvents(String companyNorm, Instant publishedAt, Duration window) {
            return events.stream().filter(e -> e.companyNorm().equals(companyNorm)
                            && !e.publishedAt().isBefore(publishedAt.minus(window))
                            && !e.publishedAt().isAfter(publishedAt.plus(window)))
                    .filter(e -> mentions.stream().anyMatch(m -> m.event().equals(e.id())
                            && m.url().equals(e.articleUrl()) && m.publishedAt() != null)).toList();
        }

        @Override public UUID insertEvent(Event event) {
            var id = UUID.randomUUID();
            events.add(new Event(id, event.company(), event.companyNorm(), event.round(), event.amountText(),
                    event.amountUsd(), event.leadInvestors(), event.sectors(), event.tech(), event.companyId(),
                    event.headline(), event.articleUrl(), event.publishedAt()));
            return id;
        }

        @Override public void updateEvent(Event event) {
            events.replaceAll(e -> e.id().equals(event.id()) ? event : e);
        }

        @Override public void insertMention(UUID eventId, UUID feedSourceId, String articleUrl, String headline, Instant publishedAt) {
            mentions.add(new Mention(eventId, feedSourceId, articleUrl, headline, publishedAt));
        }
    }
}

package dev.internradar.research;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Records feed items as funding mentions, merging reports of one round into one event. */
final class FundingRecorder {
    /** Reports of one round across outlets and days. */
    static final Duration SAME_ROUND_WINDOW = Duration.ofDays(21);

    private FundingRecorder() {}

    /**
     * @param companies catalogue company IDs keyed by normalised company name (ambiguous names omitted)
     * @return the number of new funding events
     */
    static int record(FundingStore store, Map<String, UUID> companies, UUID feedSourceId,
                      List<FundingFeedProcessor.FeedItem> items, Instant fetchedAt) {
        var ordered = new ArrayList<>(items);
        ordered.sort(Comparator.comparing(item -> item.publishedAt() == null ? fetchedAt : item.publishedAt()));
        int created = 0;
        for (var item : ordered) {
            if (store.mentionExists(item.url())) {
                continue;
            }
            var deal = HeadlineParser.parse(item.title());
            if (deal == null) {
                continue;
            }
            String norm = Names.normalizeCompany(deal.company());
            if (norm.isBlank()) {
                continue;
            }
            Instant published = item.publishedAt() == null ? fetchedAt : item.publishedAt();
            UUID companyId = companies.get(norm);
            var candidates = item.publishedAt() == null ? List.<FundingStore.Event>of()
                    : store.findEvents(norm, published, SAME_ROUND_WINDOW).stream()
                            .filter(event -> sameRound(event, deal)).toList();
            UUID eventId;
            if (candidates.size() != 1) {
                eventId = store.insertEvent(new FundingStore.Event(null, deal.company(), norm, deal.round(),
                        deal.amountText(), deal.amountUsd(), deal.leadInvestors(), deal.sectors(), deal.tech(),
                        companyId, item.title(), item.url(), published));
                created++;
            } else {
                // Later reports often add what the first one lacked (round name, lead investor).
                var event = candidates.getFirst();
                var sectors = new LinkedHashSet<>(event.sectors());
                sectors.addAll(deal.sectors());
                var merged = new FundingStore.Event(event.id(), event.company(), event.companyNorm(),
                        first(event.round(), deal.round()), first(event.amountText(), deal.amountText()),
                        first(event.amountUsd(), deal.amountUsd()), first(event.leadInvestors(), deal.leadInvestors()),
                        List.copyOf(sectors), event.tech() || deal.tech(), first(event.companyId(), companyId),
                        event.headline(), event.articleUrl(), event.publishedAt());
                if (!merged.equals(event)) {
                    store.updateEvent(merged);
                }
                eventId = event.id();
            }
            store.insertMention(eventId, feedSourceId, item.url(), item.title(), item.publishedAt());
        }
        return created;
    }

    private static boolean sameRound(FundingStore.Event event, HeadlineParser.Deal deal) {
        // Exact comparable amounts corroborate identity; known conflicts or ambiguous matches stay separate.
        return event.amountUsd() != null && Objects.equals(event.amountUsd(), deal.amountUsd())
                && compatible(event.round(), deal.round()) && compatible(event.leadInvestors(), deal.leadInvestors());
    }

    private static boolean compatible(String earlier, String later) {
        return earlier == null || later == null || earlier.strip().equalsIgnoreCase(later.strip());
    }

    private static <T> T first(T current, T later) {
        return current != null ? current : later;
    }
}

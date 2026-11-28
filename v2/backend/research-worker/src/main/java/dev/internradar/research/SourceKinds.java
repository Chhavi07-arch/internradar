package dev.internradar.research;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/** Source kinds the worker schedules, and the SQL that decides which sources are runnable. */
final class SourceKinds {
    static final String FUNDING_FEED = "funding_feed";
    static final String FUNDING_BOARDS = "funding_boards";
    static final Duration COMPANY_BOARD_WINDOW = Duration.ofMinutes(30);
    static final Duration FUNDING_WINDOW = Duration.ofHours(6);

    /** Bind {@code :boardKinds} as a comma-separated list of registered adapter kinds. */
    static final String ELIGIBLE = """
            ((s.kind = ANY(string_to_array(:boardKinds, ',')) AND s.category = 'company_board'
                AND s.board_slug IS NOT NULL AND s.company_id IS NOT NULL)
             OR (s.kind = 'funding_feed' AND s.category = 'funding_feed')
             OR (s.kind = 'funding_boards' AND s.category = 'funding_verifier'))
            """;

    /** Window length per kind, as a SQL interval expression over the source alias {@code s}. */
    static final String WINDOW = """
            CASE WHEN s.kind IN ('funding_feed', 'funding_boards') THEN interval '6 hours'
                 ELSE interval '30 minutes' END
            """;

    private SourceKinds() {}

    static String boardKinds(Collection<? extends SourceAdapter> adapters) {
        var kinds = adapters.stream().map(SourceAdapter::kind).sorted().collect(Collectors.toList());
        for (String kind : kinds) {
            if (!kind.matches("[a-z][a-z0-9_]*") || List.of(FUNDING_FEED, FUNDING_BOARDS).contains(kind)) {
                throw new IllegalStateException("Invalid adapter kind " + kind);
            }
        }
        return String.join(",", kinds);
    }
}

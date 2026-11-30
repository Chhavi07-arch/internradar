package dev.internradar.research;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AshbyAdapterTest {
    private static final String INTERN = """
            {"id":"0d9f6f1a-1111-4222-8333-444455556666","title":"AI Engineer Intern","department":"Engineering",
             "location":"Bengaluru","secondaryLocations":[{"location":"Mumbai","address":{}},{"location":"Bengaluru"}],
             "employmentType":"Intern","isListed":true,"isRemote":false,"workplaceType":"OnSite",
             "publishedAt":"2026-11-10T09:15:00.123+00:00","jobUrl":"https://jobs.ashbyhq.com/sarvam/0d9f6f1a",
             "applyUrl":"https://jobs.ashbyhq.com/sarvam/0d9f6f1a/application","descriptionPlain":"Train models."}
            """;
    private static final String REMOTE = """
            {"id":"r1","title":"Researcher","location":"Remote","workplaceType":"Remote","employmentType":"FullTime",
             "jobUrl":"https://jobs.ashbyhq.com/sarvam/r1"}
            """;
    private static final String UNLISTED = """
            {"id":"u1","title":"Hidden","location":"Pune","isListed":false,"jobUrl":"https://jobs.ashbyhq.com/sarvam/u1"}
            """;

    @Test
    void readsOnlyJobLocalCompensationAndPreservesTierCurrencyAndPeriod() throws Exception {
        String paid = """
                {"id":"paid","title":"Intern","jobUrl":"https://jobs.ashbyhq.com/sarvam/paid",
                 "compensation":{"compensationTiers":[{"title":"India","components":[
                   {"compensationType":"Salary","currencyCode":"INR","interval":"1 MONTH","minValue":25000,"maxValue":30000},
                   {"compensationType":"EquityPercentage","interval":"NONE","minValue":0.25,"maxValue":0.5}
                 ]},{"title":"US","components":[
                   {"compensationType":"Salary","currencyCode":"USD","interval":"1 HOUR","minValue":27.50,"maxValue":32.50}
                 ]}]}}
                """;
        var postings = parse("{\"compensation\":{\"compensationTierSummary\":\"EUR 300/week\"},\"jobs\":["
                + paid + "," + REMOTE + "]}");
        assertEquals(List.of("India: INR 25000–30000 / 1 month", "India: Equity: 0.25%–0.5%",
                "US: USD 27.5–32.5 / 1 hour"), postings.getFirst().compensation());
        assertEquals(List.of(), postings.getLast().compensation());
    }

    @Test
    void acceptsJobLocalSummaryComponentsWithoutTiers() throws Exception {
        var job = REMOTE.replace("\"id\":", """
                "compensation":{"summaryComponents":[{"compensationType":"Salary","currencyCode":"GBP",
                  "interval":"1 YEAR","minValue":50000,"maxValue":50000}]},"id":
                """);
        assertEquals(List.of("GBP 50000 / 1 year"), parse("{\"jobs\":[" + job + "]}").getFirst().compensation());
    }

    @Test
    void mapsListedJobsAndJoinsSecondaryLocations() throws Exception {
        var postings = parse("{\"apiVersion\":\"1\",\"jobs\":[" + INTERN + "," + UNLISTED + "," + REMOTE + "]}");
        assertEquals(List.of(
                new Posting("0d9f6f1a-1111-4222-8333-444455556666", "AI Engineer Intern", "Bengaluru; Mumbai",
                        "https://jobs.ashbyhq.com/sarvam/0d9f6f1a", "Train models.",
                        Instant.parse("2026-11-10T09:15:00.123Z"), null, true, false),
                new Posting("r1", "Researcher", "Remote", "https://jobs.ashbyhq.com/sarvam/r1", null, null, null,
                        false, true)), postings);
    }

    @Test
    void isRemoteFlagMarksRemote() throws Exception {
        var posting = parse("{\"jobs\":[" + REMOTE.replace("\"workplaceType\":\"Remote\"", "\"isRemote\":true") + "]}").getFirst();
        assertTrue(posting.remote());
    }

    @Test
    void acceptsEmptyBoard() throws Exception {
        assertTrue(parse("{\"jobs\":[]}").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[]", "{}", "null", "{\"jobs\":null}", "{\"jobs\":{}}", "{\"jobs\":[]} {}",
            "{\"jobs\":[],\"jobs\":[]}", "{\"jobs\":[null]}"})
    void refusesMalformedEnvelope(String payload) {
        assertThrows(InvalidSnapshotException.class, () -> parse(payload));
    }

    @Test
    void rejectsWholeSnapshotForAnyMalformedJobEvenIfUnlisted() {
        for (String invalid : List.of(REMOTE, REMOTE.replace("Researcher", ""), REMOTE.replace("\"r1\"", "1"),
                REMOTE.replace("https://jobs", "javascript://jobs"), REMOTE.replace("\"r1\",", "\"r2\",\"publishedAt\":\"x\","),
                REMOTE.replace("\"r1\",", "\"r2\",\"isRemote\":\"yes\","),
                REMOTE.replace("\"r1\",", "\"r2\",\"secondaryLocations\":\"Pune\","),
                UNLISTED.replace("\"u1\"", "\"r1\""), UNLISTED.replace("false", "\"no\""))) {
            assertThrows(InvalidSnapshotException.class,
                    () -> parse("{\"jobs\":[" + REMOTE + "," + invalid + "]}"), invalid);
        }
    }

    @Test
    void fetchesFixedHost() throws Exception {
        var transport = new FixtureTransport().ok("https://api.ashbyhq.com/posting-api/job-board/sarvam?includeCompensation=true",
                "{\"jobs\":[" + INTERN + "]}");
        var postings = new AshbyAdapter(transport.fetcher())
                .fetch(new SourceRef(null, "ashby", "sarvam", "https://elsewhere.example/"));
        assertEquals(1, postings.size());
        assertEquals(List.of(URI.create("https://api.ashbyhq.com/posting-api/job-board/sarvam?includeCompensation=true")), transport.uris());
    }

    private static List<Posting> parse(String payload) throws InvalidSnapshotException {
        return AshbyAdapter.parseSnapshot(payload.getBytes(StandardCharsets.UTF_8));
    }
}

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

class LeverAdapterTest {
    private static final String INTERN = """
            {"id":"5f0c2d1e-aaaa-4bbb-8ccc-123456789abc","text":"Backend Engineering Intern",
             "categories":{"commitment":"Internship - 6 months","location":"Bengaluru","team":"Engineering"},
             "hostedUrl":"https://jobs.lever.co/cred/5f0c2d1e-aaaa-4bbb-8ccc-123456789abc",
             "applyUrl":"https://jobs.lever.co/cred/5f0c2d1e-aaaa-4bbb-8ccc-123456789abc/apply",
             "createdAt":1763452800000,"workplaceType":"onsite","descriptionPlain":"Build things."}
            """;
    private static final String REMOTE = """
            {"id":"b2","text":"Staff Engineer","categories":{"location":"US-Remote","commitment":"Full-time"},
             "hostedUrl":"https://jobs.lever.co/cred/b2","workplaceType":"remote"}
            """;

    @Test
    void prefersStructuredRangeAndFallsBackToExplicitSalaryText() throws Exception {
        var paid = INTERN.replace("\"id\":", """
                "salaryRange":{"currency":"USD","interval":"per-hour","min":20.25,"max":30},
                "salaryDescriptionPlain":"The rate depends on experience.","id":
                """);
        var textOnly = REMOTE.replace("\"id\":", """
                "salaryRange":{"min":"bad","max":2},"salaryDescription":"<p>€2,000–€2,400 per month</p>","id":
                """);
        var postings = parse("[" + paid + "," + textOnly + "]");
        assertEquals(List.of("USD 20.25–30 / per-hour"), postings.getFirst().compensation());
        assertEquals(List.of("€2,000–€2,400 per month"), postings.getLast().compensation());
    }

    @Test
    void doesNotInventCurrencyPeriodOrPayStatus() throws Exception {
        var unknown = INTERN.replace("\"id\":", """
                "salaryRange":{"min":20,"max":30},"salaryDescriptionPlain":"Competitive salary","id":
                """);
        var noPeriod = REMOTE.replace("\"id\":", """
                "salaryRange":{"currency":"CAD","max":90000},"id":
                """);
        var postings = parse("[" + unknown + "," + noPeriod + "]");
        assertTrue(postings.getFirst().compensation().isEmpty());
        assertEquals(List.of("Up to CAD 90000"), postings.getLast().compensation());
    }

    @Test
    void mapsLeverPostings() throws Exception {
        var postings = parse("[" + INTERN + "," + REMOTE + "]");
        assertEquals(List.of(
                new Posting("5f0c2d1e-aaaa-4bbb-8ccc-123456789abc", "Backend Engineering Intern", "Bengaluru",
                        "https://jobs.lever.co/cred/5f0c2d1e-aaaa-4bbb-8ccc-123456789abc", "Build things.",
                        Instant.ofEpochMilli(1763452800000L), null, true, false),
                new Posting("b2", "Staff Engineer", "US-Remote", "https://jobs.lever.co/cred/b2", null, null, null,
                        false, true)), postings);
    }

    @Test
    void acceptsEmptyBoard() throws Exception {
        assertTrue(parse("[]").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "null", "{\"jobs\":[]}", "[", "[] []", "[null]", "[1]"})
    void refusesMalformedEnvelope(String payload) {
        assertThrows(InvalidSnapshotException.class, () -> parse(payload));
    }

    @Test
    void rejectsWholeSnapshotForAnyMalformedPosting() {
        for (String invalid : List.of(REMOTE, REMOTE.replace("\"b2\"", "7"), REMOTE.replace("Staff Engineer", " "),
                REMOTE.replace("https://jobs", "http://jobs"), REMOTE.replace("\"b2\",", "\"b3\",\"createdAt\":\"yesterday\","),
                REMOTE.replace("{\"location\":\"US-Remote\",\"commitment\":\"Full-time\"}", "[]"),
                REMOTE.replace("\"b2\",", "\"b3\",\"createdAt\":-1,"))) {
            assertThrows(InvalidSnapshotException.class, () -> parse("[" + REMOTE + "," + invalid + "]"), invalid);
        }
    }

    @Test
    void fetchesFixedHostAndIgnoresEndpointUrl() throws Exception {
        var transport = new FixtureTransport().ok("https://api.lever.co/v0/postings/cred?mode=json", "[" + INTERN + "]");
        var postings = new LeverAdapter(transport.fetcher())
                .fetch(new SourceRef(null, "lever", "cred", "https://attacker.example/feed"));
        assertEquals(1, postings.size());
        assertEquals(List.of(URI.create("https://api.lever.co/v0/postings/cred?mode=json")), transport.uris());
        assertEquals(HttpFetcher.USER_AGENT, transport.requests.getFirst().headers().firstValue("User-Agent").orElseThrow());
    }

    @Test
    void invalidSlugNeverReachesTransport() {
        var adapter = new LeverAdapter(new HttpFetcher((r, h) -> { throw new AssertionError("unexpected I/O"); },
                java.time.Duration.ofSeconds(1)));
        for (String slug : new String[] {null, "", "../cred", "cred?mode=json", "Cred"}) {
            assertThrows(IllegalArgumentException.class, () -> adapter.fetch(new SourceRef(null, "lever", slug, null)));
        }
    }

    private static List<Posting> parse(String payload) throws InvalidSnapshotException {
        return LeverAdapter.parseSnapshot(payload.getBytes(StandardCharsets.UTF_8));
    }
}

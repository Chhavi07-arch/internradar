package dev.internradar.research;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class FundingBoardVerifierTest {
    private static final Instant LATER = Instant.now().plus(Duration.ofMinutes(5));

    private static FixtureTransport ashby(String slug, String title, List<String> locations) {
        var jobs = new ArrayList<String>();
        for (int i = 0; i < locations.size(); i++) {
            jobs.add("{\"id\":\"" + i + "\",\"title\":\"Engineer\",\"location\":\"" + locations.get(i)
                    + "\",\"jobUrl\":\"https://j/" + i + "\"}");
        }
        return new FixtureTransport()
                .ok("https://api.ashbyhq.com/posting-api/job-board/" + slug + "?includeCompensation=true", "{\"jobs\":[" + String.join(",", jobs) + "]}")
                .ok("https://jobs.ashbyhq.com/" + slug, "<html><head><title>" + title + "</title></head></html>");
    }

    private static Optional<FundingBoardVerifier.BoardMatch> check(FixtureTransport transport, String company, String slug)
            throws Exception {
        return new FundingBoardVerifier.BoardFinder(transport.fetcher()).check(company, "ashby", slug, LATER);
    }

    @Test
    void boardAcceptedWhenNameMatchesAndHiresInIndia() throws Exception {
        var match = check(ashby("sarvam", "Sarvam Jobs", List.of("Bengaluru", "SF")), "Sarvam AI", "sarvam");
        assertEquals(Optional.of(new FundingBoardVerifier.BoardMatch("ashby", "sarvam", 2, 1)), match);
    }

    @Test
    void boardRejectedWhenItBelongsToAnotherCompany() throws Exception {
        // Real case: jobs.ashbyhq.com/navi is a San Francisco startup, not Navi the fintech.
        var transport = ashby("navi", "Navi AI Jobs", List.of("San Francisco"));
        assertEquals(Optional.empty(), check(transport, "Navi", "navi"));
        assertEquals(1, transport.requests.size(), "No India presence: the page is never fetched");
    }

    @Test
    void boardRejectedWhenNameDiffers() throws Exception {
        assertEquals(Optional.empty(), check(ashby("slice", "Slice Pizza Jobs", List.of("Bengaluru")), "Slice", "slice"));
    }

    @Test
    void boardRejectedWhenOnlyUsRemote() throws Exception {
        assertEquals(Optional.empty(), check(ashby("acme", "Acme Jobs", List.of("US-Remote")), "Acme", "acme"));
        var accepted = check(ashby("acme", "Acme Jobs", List.of("US-Remote", "Remote - APAC")), "Acme", "acme");
        assertEquals(1, accepted.orElseThrow().indiaJobs());
    }

    @Test
    void boardRejectedWhenEmptyOrMissingOrMalformed() throws Exception {
        assertEquals(Optional.empty(), check(ashby("acme", "Acme Jobs", List.of()), "Acme", "acme"));
        assertEquals(Optional.empty(), check(new FixtureTransport(), "Acme", "acme"));
        var malformed = new FixtureTransport().ok("https://api.ashbyhq.com/posting-api/job-board/acme?includeCompensation=true", "{\"jobs\":7}");
        assertEquals(Optional.empty(), check(malformed, "Acme", "acme"));
        var noPage = new FixtureTransport().ok("https://api.ashbyhq.com/posting-api/job-board/acme?includeCompensation=true",
                "{\"jobs\":[{\"id\":\"1\",\"title\":\"E\",\"location\":\"Pune\",\"jobUrl\":\"https://j/1\"}]}");
        assertEquals(Optional.empty(), check(noPage, "Acme", "acme"));
    }

    @Test
    void greenhouseAndLeverTitlesAreRecognised() throws Exception {
        var transport = new FixtureTransport()
                .ok("https://boards-api.greenhouse.io/v1/boards/cloudsek/jobs?content=true",
                        "{\"jobs\":[{\"id\":1,\"title\":\"SDE Intern\",\"absolute_url\":\"https://x/1\",\"location\":{\"name\":\"Bengaluru, India\"}}]}")
                .ok("https://job-boards.greenhouse.io/cloudsek", "<title>Jobs at CloudSEK</title>")
                .ok("https://api.lever.co/v0/postings/meesho?mode=json",
                        "[{\"id\":\"a\",\"text\":\"SDE\",\"hostedUrl\":\"https://jobs.lever.co/meesho/a\",\"workplaceType\":\"remote\"}]")
                .ok("https://jobs.lever.co/meesho", "<TITLE lang=\"en\">\n  Meesho &amp; Co\n</TITLE>");
        var finder = new FundingBoardVerifier.BoardFinder(transport.fetcher());
        assertTrue(finder.check("CloudSEK", "greenhouse", "cloudsek", LATER).isPresent());
        assertTrue(finder.check("Meesho", "lever", "meesho", LATER).isEmpty(), "\"Meesho and Co\" is another name");
        transport.ok("https://jobs.lever.co/meesho", "<title>Meesho</title>");
        assertTrue(finder.check("Meesho", "lever", "meesho", LATER).isPresent());
    }

    @Test
    void findTriesSlugsInOrderAshbyGreenhouseLever() throws Exception {
        var transport = ashby("bolna", "Bolna Jobs", List.of("Bengaluru"));
        var match = new FundingBoardVerifier.BoardFinder(transport.fetcher()).find("Bolna", LATER);
        assertEquals("bolna", match.orElseThrow().slug());

        var none = new FixtureTransport();
        assertEquals(Optional.empty(), new FundingBoardVerifier.BoardFinder(none.fetcher()).find("Humyn Labs", LATER));
        assertEquals(List.of(
                "https://api.ashbyhq.com/posting-api/job-board/humyn?includeCompensation=true",
                "https://boards-api.greenhouse.io/v1/boards/humyn/jobs?content=true",
                "https://api.lever.co/v0/postings/humyn?mode=json",
                "https://api.ashbyhq.com/posting-api/job-board/humynai?includeCompensation=true"), none.uris().subList(0, 4).stream().map(URI::toString).toList());
        assertEquals(12, none.requests.size());
    }

    @Test
    void probeReportsOnlyFinishedChecks() throws Exception {
        var transport = ashby("bolna", "Bolna Jobs", List.of("Bengaluru"));
        var verifier = new FundingBoardVerifier(null, new FundingBoardVerifier.BoardFinder(transport.fetcher()), Duration.ofSeconds(30));
        var outcomes = verifier.probe(List.of(new FundingBoardVerifier.Candidate("bolna", "Bolna"),
                new FundingBoardVerifier.Candidate("humyn", "Humyn Labs")));
        assertEquals(2, outcomes.size());
        assertEquals("ashby", outcomes.get(0).match().orElseThrow().kind());
        assertEquals(Optional.empty(), outcomes.get(1).match());

        // An exhausted budget leaves the company unchecked, so it stays due for the next run.
        var expired = new FundingBoardVerifier(null, new FundingBoardVerifier.BoardFinder(transport.fetcher()), Duration.ofSeconds(-1));
        assertEquals(List.of(), expired.probe(List.of(new FundingBoardVerifier.Candidate("bolna", "Bolna"))));
    }

    @Test
    void hungRequestsAreBoundedByTheFetcherTimeout() throws Exception {
        HttpFetcher.Transport hang = (request, handler) -> new CompletableFuture<>();
        var verifier = new FundingBoardVerifier(null,
                new FundingBoardVerifier.BoardFinder(new HttpFetcher(hang, Duration.ofMillis(20))), Duration.ofMillis(100));
        long started = System.nanoTime();
        var outcomes = verifier.probe(List.of(new FundingBoardVerifier.Candidate("bolna", "Bolna")));
        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(FundingBoardVerifier.REQUEST_TIMEOUT.plusSeconds(2)) < 0);
        assertTrue(outcomes.isEmpty() || outcomes.getFirst().match().isEmpty());
    }

    @Test
    void extractsPageTitles() {
        assertEquals(Optional.of("Jobs at Foo & Bar"),
                FundingBoardVerifier.BoardFinder.pageTitle("<title>Jobs at Foo &amp; Bar</title>".getBytes(StandardCharsets.UTF_8)));
        assertEquals(Optional.empty(), FundingBoardVerifier.BoardFinder.pageTitle("<html></html>".getBytes(StandardCharsets.UTF_8)));
    }
}

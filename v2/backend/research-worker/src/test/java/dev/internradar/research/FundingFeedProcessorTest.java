package dev.internradar.research;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FundingFeedProcessorTest {
    private static final String FEED = """
            <rss><channel>
              <item><title> Botsync raises $11M\r\n </title><link>https://x.com/a</link>
                    <pubDate>Wed, 18 Nov 2026 18:10:59 +0530</pubDate></item>
              <item><title>No link</title></item>
              <item><title>Bad link</title><link>javascript:alert(1)</link></item>
              <item><title><![CDATA[Bolna raises $6 Mn]]></title><link> https://x.com/b </link><pubDate>garbage</pubDate></item>
            </channel></rss>
            """;

    @Test
    void parsesRssItems() throws Exception {
        var items = FundingFeedProcessor.parse(FEED.getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of(
                new FundingFeedProcessor.FeedItem("Botsync raises $11M", "https://x.com/a", Instant.parse("2026-11-18T12:40:59Z")),
                new FundingFeedProcessor.FeedItem("Bolna raises $6 Mn", "https://x.com/b", null)), items);
    }

    @Test
    void acceptsAnEmptyChannelAndGmtDates() throws Exception {
        assertTrue(FundingFeedProcessor.parse("<rss version=\"2.0\"><channel><title>x</title></channel></rss>"
                .getBytes(StandardCharsets.UTF_8)).isEmpty());
        assertEquals(Instant.parse("2026-11-18T10:00:00Z"), FundingFeedProcessor.published("Wed, 18 Nov 2026 10:00:00 GMT"));
        assertNull(FundingFeedProcessor.published(""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<rss><channel>", "<html><body>Not a feed</body></html>", "<rss></rss>",
            "{\"items\":[]}", "<!DOCTYPE rss [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><rss><channel>&x;</channel></rss>"})
    void malformedFeedsAreInvalidNotEmpty(String body) {
        assertThrows(InvalidSnapshotException.class, () -> FundingFeedProcessor.parse(body.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void fetchesWithUserAgentAndFollowsOnlySameSiteHttpsRedirects() throws Exception {
        var transport = new FixtureTransport()
                .status("https://entrackr.com/rss", 301, Map.of("Location", List.of("https://www.entrackr.com/rss/")))
                .ok("https://www.entrackr.com/rss/", FEED);
        var processor = new FundingFeedProcessor(null, transport.fetcher());
        var items = processor.fetch(new SourceRef(null, "funding_feed", null, "https://entrackr.com/rss"));
        assertEquals(2, items.size());
        assertEquals(List.of(URI.create("https://entrackr.com/rss"), URI.create("https://www.entrackr.com/rss/")), transport.uris());
        assertEquals("InternRadar/0.1 (+https://github.com/Chhavi07-arch/internradar)",
                transport.requests.getFirst().headers().firstValue("User-Agent").orElseThrow());

        var offsite = new FixtureTransport()
                .status("https://inc42.com/feed/", 302, Map.of("Location", List.of("https://evil.example/feed")));
        var failure = assertThrows(HttpStatusException.class, () -> new FundingFeedProcessor(null, offsite.fetcher())
                .fetch(new SourceRef(null, "funding_feed", null, "https://inc42.com/feed/")));
        assertEquals(302, failure.statusCode());
        assertEquals(1, offsite.requests.size());
    }

    @Test
    void redirectRules() {
        var from = URI.create("https://inc42.com/feed/");
        assertEquals(Optional.of(URI.create("https://inc42.com/feed")),
                FundingFeedProcessor.redirectTarget(from, Optional.of("/feed")));
        assertEquals(Optional.empty(), FundingFeedProcessor.redirectTarget(from, Optional.of("http://inc42.com/feed")));
        assertEquals(Optional.empty(), FundingFeedProcessor.redirectTarget(from, Optional.of("https://inc42.com.evil.example/")));
        assertEquals(Optional.empty(), FundingFeedProcessor.redirectTarget(from, Optional.of("https://user@inc42.com/")));
        assertEquals(Optional.empty(), FundingFeedProcessor.redirectTarget(from, Optional.empty()));
    }

    @Test
    void refusesNonHttpsFeedUrls() {
        for (String url : new String[] {null, "http://entrackr.com/rss", "internal://funding-board-verification", "file:///x"}) {
            assertThrows(InvalidSnapshotException.class, () -> FundingFeedProcessor.feedUri(url));
        }
    }

    @Test
    void tooManyItemsIsInvalid() {
        var body = new StringBuilder("<rss><channel>");
        for (int i = 0; i <= FundingFeedProcessor.MAX_ITEMS; i++) body.append("<item><title>t</title></item>");
        body.append("</channel></rss>");
        assertThrows(InvalidSnapshotException.class,
                () -> FundingFeedProcessor.parse(body.toString().getBytes(StandardCharsets.UTF_8)));
    }
}

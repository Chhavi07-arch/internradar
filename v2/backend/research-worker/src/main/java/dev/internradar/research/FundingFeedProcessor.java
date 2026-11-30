package dev.internradar.research;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/** Reads one public startup-news RSS feed and records the funding rounds it announces. */
@Component
class FundingFeedProcessor {
    static final int MAX_FEED_BYTES = 4 * 1024 * 1024;
    static final int MAX_ITEMS = 500;
    static final int MAX_REDIRECTS = 3;
    private static final String ACCEPT = "application/rss+xml, application/xml;q=0.9, text/xml;q=0.8";
    private static final Pattern HTTP_URL = Pattern.compile("^https?://\\S+$");
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    record FeedItem(String title, String url, Instant publishedAt) {}

    private final JdbcClient jdbc;
    private final HttpFetcher http;

    @Autowired
    FundingFeedProcessor(JdbcClient jdbc) {
        this(jdbc, HttpFetcher.standard());
    }

    FundingFeedProcessor(JdbcClient jdbc, HttpFetcher http) {
        this.jdbc = jdbc;
        this.http = http;
    }

    /** Fetches and fully parses the feed; a malformed feed throws {@link InvalidSnapshotException}. */
    List<FeedItem> fetch(SourceRef source) throws IOException {
        URI uri = feedUri(source.endpointUrl());
        for (int hop = 0; ; hop++) {
            try {
                return parse(http.get(uri, ACCEPT, MAX_FEED_BYTES));
            } catch (HttpStatusException redirect) {
                if (!REDIRECTS.contains(redirect.statusCode()) || hop >= MAX_REDIRECTS) {
                    throw redirect;
                }
                var next = redirectTarget(uri, redirect.location());
                if (next.isEmpty()) {
                    throw redirect;
                }
                uri = next.get();
            }
        }
    }

    static URI feedUri(String endpoint) throws InvalidSnapshotException {
        try {
            var uri = endpoint == null ? null : URI.create(endpoint.strip());
            if (uri != null && "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                return uri;
            }
        } catch (IllegalArgumentException ignored) {
            // fall through
        }
        throw new InvalidSnapshotException("Funding feed URL must be an https URL");
    }

    /** Follow only to https on the same host, ignoring a leading "www.". */
    static Optional<URI> redirectTarget(URI from, Optional<String> location) {
        if (location.isEmpty()) {
            return Optional.empty();
        }
        try {
            URI target = from.resolve(location.get().strip());
            if ("https".equals(target.getScheme()) && target.getHost() != null && target.getUserInfo() == null
                    && siteHost(target.getHost()).equals(siteHost(from.getHost()))
                    && (target.getPort() == -1 || target.getPort() == 443)) {
                return Optional.of(target);
            }
        } catch (IllegalArgumentException ignored) {
            // invalid Location header
        }
        return Optional.empty();
    }

    private static String siteHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.startsWith("www.") ? lower.substring(4) : lower;
    }

    static List<FeedItem> parse(byte[] body) throws InvalidSnapshotException {
        final org.w3c.dom.Document document;
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new ErrorHandler() {
                @Override public void warning(SAXParseException e) {}
                @Override public void error(SAXParseException e) throws SAXException { throw e; }
                @Override public void fatalError(SAXParseException e) throws SAXException { throw e; }
            });
            document = builder.parse(new ByteArrayInputStream(body));
        } catch (SAXException | IOException e) {
            throw new InvalidSnapshotException("Invalid RSS XML", e);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
        var root = document.getDocumentElement();
        if (root == null || !Set.of("rss", "rdf:RDF").contains(root.getTagName())
                || document.getElementsByTagName("channel").getLength() == 0) {
            throw new InvalidSnapshotException("Not an RSS feed");
        }
        var nodes = document.getElementsByTagName("item");
        if (nodes.getLength() > MAX_ITEMS) {
            throw new InvalidSnapshotException("RSS feed has too many items");
        }
        var items = new ArrayList<FeedItem>();
        for (int i = 0; i < nodes.getLength(); i++) {
            var item = (Element) nodes.item(i);
            String title = HeadlineParser.collapse(childText(item, "title"));
            String link = childText(item, "link").strip();
            if (title.isEmpty() || !isHttpUrl(link)) {
                continue;
            }
            items.add(new FeedItem(title, link, published(childText(item, "pubDate"))));
        }
        return List.copyOf(items);
    }

    private static String childText(Element parent, String name) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && element.getTagName().equals(name)) {
                return element.getTextContent();
            }
        }
        return "";
    }

    static boolean isHttpUrl(String value) {
        if (value.length() > 2048 || !HTTP_URL.matcher(value).matches()) {
            return false;
        }
        try {
            var uri = URI.create(value);
            return uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static Instant published(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ZonedDateTime.parse(HeadlineParser.collapse(raw), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Call inside the claim's transaction, after the claim is locked. Writes all items or none. */
    int record(UUID feedSourceId, List<FeedItem> items, Instant fetchedAt) {
        // Serialise funding writes so concurrent feeds cannot create two events for one round.
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext('internradar.funding_events'))) l")
                .query(Integer.class).single();
        return FundingRecorder.record(new JdbcFundingStore(jdbc), companiesByName(jdbc), feedSourceId, items, fetchedAt);
    }

    /** Catalogue company IDs keyed by normalised name; names shared by two companies are left out. */
    static Map<String, UUID> companiesByName(JdbcClient jdbc) {
        var byName = new HashMap<String, UUID>();
        var ambiguous = new HashSet<String>();
        jdbc.sql("SELECT id, name FROM catalogue.companies").query((row, n) -> {
            String norm = Names.normalizeCompany(row.getString("name"));
            UUID id = row.getObject("id", UUID.class);
            if (!norm.isBlank() && byName.putIfAbsent(norm, id) != null && !byName.get(norm).equals(id)) {
                ambiguous.add(norm);
            }
            return null;
        }).list();
        ambiguous.forEach(byName::remove);
        return byName;
    }

    static final class JdbcFundingStore implements FundingStore {
        private final JdbcClient jdbc;

        JdbcFundingStore(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public boolean mentionExists(String articleUrl) {
            return jdbc.sql("SELECT EXISTS (SELECT 1 FROM catalogue.funding_mentions WHERE article_url = :url)")
                    .param("url", articleUrl).query(Boolean.class).single();
        }

        @Override
        public List<Event> findEvents(String companyNorm, Instant publishedAt, Duration window) {
            return jdbc.sql("""
                    SELECT id, company, company_norm, round, amount_text, amount_usd::bigint AS amount_usd,
                        lead_investors, array_to_string(sectors, ',') AS sectors, is_tech, company_id,
                        headline, article_url, published_at
                    FROM catalogue.funding_events
                    WHERE company_norm = :norm AND published_at BETWEEN :from AND :to
                      AND EXISTS (SELECT 1 FROM catalogue.funding_mentions m
                          WHERE m.event_id = funding_events.id AND m.article_url = funding_events.article_url
                            AND m.published_at IS NOT NULL)
                    ORDER BY abs(extract(epoch FROM published_at - CAST(:at AS timestamptz))), id
                    FOR UPDATE
                    """).param("norm", companyNorm).param("from", utc(publishedAt.minus(window)))
                    .param("to", utc(publishedAt.plus(window))).param("at", utc(publishedAt))
                    .query((row, n) -> {
                        Long usd = row.getObject("amount_usd", Long.class);
                        String sectors = row.getString("sectors");
                        return new Event(row.getObject("id", UUID.class), row.getString("company"),
                                row.getString("company_norm"), row.getString("round"), row.getString("amount_text"),
                                usd, row.getString("lead_investors"),
                                sectors == null || sectors.isEmpty() ? List.of() : Arrays.asList(sectors.split(",")),
                                row.getBoolean("is_tech"), row.getObject("company_id", UUID.class),
                                row.getString("headline"), row.getString("article_url"),
                                row.getObject("published_at", OffsetDateTime.class).toInstant());
                    }).list();
        }

        @Override
        public UUID insertEvent(Event event) {
            return jdbc.sql("""
                    INSERT INTO catalogue.funding_events (company, company_norm, round, amount_text, amount_usd,
                        lead_investors, sectors, is_tech, headline, article_url, published_at, company_id)
                    VALUES (:company, :norm, :round, :amountText, :amountUsd, :lead,
                        string_to_array(:sectors, ','), :tech, :headline, :url, :published, :companyId)
                    RETURNING id
                    """).param("company", event.company()).param("norm", event.companyNorm())
                    .param("round", event.round()).param("amountText", event.amountText())
                    .param("amountUsd", event.amountUsd()).param("lead", event.leadInvestors())
                    .param("sectors", String.join(",", event.sectors())).param("tech", event.tech())
                    .param("headline", event.headline()).param("url", event.articleUrl())
                    .param("published", utc(event.publishedAt())).param("companyId", event.companyId())
                    .query(UUID.class).single();
        }

        @Override
        public void updateEvent(Event event) {
            jdbc.sql("""
                    UPDATE catalogue.funding_events SET round = :round, amount_text = :amountText,
                        amount_usd = :amountUsd, lead_investors = :lead, sectors = string_to_array(:sectors, ','),
                        is_tech = :tech, company_id = :companyId
                    WHERE id = :id
                    """).param("id", event.id()).param("round", event.round())
                    .param("amountText", event.amountText()).param("amountUsd", event.amountUsd())
                    .param("lead", event.leadInvestors()).param("sectors", String.join(",", event.sectors()))
                    .param("tech", event.tech()).param("companyId", event.companyId()).update();
        }

        @Override
        public void insertMention(UUID eventId, UUID feedSourceId, String articleUrl, String headline, Instant publishedAt) {
            jdbc.sql("""
                    INSERT INTO catalogue.funding_mentions (event_id, feed_source_id, article_url, headline, published_at)
                    VALUES (:event, :feed, :url, :headline, :published)
                    ON CONFLICT (article_url) DO NOTHING
                    """).param("event", eventId).param("feed", feedSourceId).param("url", articleUrl)
                    .param("headline", headline).param("published", publishedAt == null ? null : utc(publishedAt))
                    .update();
        }

        private static OffsetDateTime utc(Instant instant) {
            return instant.atOffset(ZoneOffset.UTC);
        }
    }
}

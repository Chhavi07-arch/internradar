package dev.internradar.research;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds a funded company's public careers board on Ashby, Greenhouse or Lever. Guessing slugs is easy;
 * guessing the right company is not (jobs.ashbyhq.com/navi is not Navi the Indian fintech). A board
 * is accepted only when its API lists a role open to India and its public page title names the company.
 */
@Component
class FundingBoardVerifier {
    private static final Logger log = LoggerFactory.getLogger(FundingBoardVerifier.class);
    static final int MAX_BATCH = 15;
    static final int CONCURRENCY = 4;
    static final int MAX_CANDIDATE_SCAN = 200;
    /** No new request starts after this; in-flight requests finish within {@link #REQUEST_TIMEOUT}. */
    static final Duration BUDGET = Duration.ofSeconds(75);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    static final int MAX_PAGE_BYTES = 2 * 1024 * 1024;

    record Candidate(String companyNorm, String company) {}

    record BoardMatch(String kind, String slug, int jobs, int indiaJobs) {}

    /** A finished check; candidates the budget did not reach have no outcome and stay due. */
    record Outcome(Candidate candidate, Optional<BoardMatch> match, boolean incomplete) {}

    record Probe(Optional<BoardMatch> match, boolean incomplete) {}

    record Plan(List<Outcome> outcomes, List<String> alreadyLinked) {
        static final Plan EMPTY = new Plan(List.of(), List.of());
    }

    private final JdbcClient jdbc;
    private final BoardFinder finder;
    private final Duration budget;

    @Autowired
    FundingBoardVerifier(JdbcClient jdbc) {
        this(jdbc, new BoardFinder(HttpFetcher.standard().withTimeout(REQUEST_TIMEOUT)), BUDGET);
    }

    FundingBoardVerifier(JdbcClient jdbc, BoardFinder finder, Duration budget) {
        this.jdbc = jdbc;
        this.finder = finder;
        this.budget = budget;
    }

    /** Phase one, outside any transaction: choose a bounded batch and probe boards. */
    Plan verify() throws InterruptedIOException {
        var linked = linkedCompanyNames();
        var batch = new ArrayList<Candidate>();
        var alreadyLinked = new ArrayList<String>();
        for (var candidate : candidates()) {
            if (linked.contains(candidate.companyNorm())) {
                alreadyLinked.add(candidate.companyNorm());
            } else if (batch.size() < MAX_BATCH) {
                batch.add(candidate);
            }
        }
        return new Plan(probe(batch), List.copyOf(alreadyLinked));
    }

    List<Outcome> probe(List<Candidate> batch) throws InterruptedIOException {
        if (batch.isEmpty()) {
            return List.of();
        }
        Instant deadline = Instant.now().plus(budget);
        var pool = Executors.newFixedThreadPool(CONCURRENCY, Thread.ofVirtual().name("funding-board-", 0).factory());
        var futures = new LinkedHashMap<Candidate, Future<Probe>>();
        try {
            for (var candidate : batch) {
                futures.put(candidate, pool.submit(() -> finder.probe(candidate.company(), deadline)));
            }
            var outcomes = new ArrayList<Outcome>();
            Instant waitUntil = deadline.plus(REQUEST_TIMEOUT).plusSeconds(1);
            for (var entry : futures.entrySet()) {
                long wait = Math.max(0, Duration.between(Instant.now(), waitUntil).toNanos());
                try {
                    var probe = entry.getValue().get(wait, TimeUnit.NANOSECONDS);
                    outcomes.add(new Outcome(entry.getKey(), probe.match(), probe.incomplete()));
                } catch (TimeoutException | ExecutionException unfinished) {
                    log.debug("Board check for {} did not finish", entry.getKey().company(), unfinished);
                }
            }
            return List.copyOf(outcomes);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            var interrupted = new InterruptedIOException("Interrupted verifying funding boards");
            interrupted.initCause(e);
            throw interrupted;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Candidate> candidates() {
        return jdbc.sql("""
                SELECT company_norm, company FROM (
                    SELECT DISTINCT ON (e.company_norm) e.company_norm, e.company, e.published_at
                    FROM catalogue.funding_events e
                    WHERE e.is_tech AND e.board_slug IS NULL AND e.published_at >= now() - interval '180 days'
                      AND (e.board_checked_at IS NULL OR e.board_checked_at < now() - interval '7 days')
                    ORDER BY e.company_norm, e.published_at DESC
                ) due
                ORDER BY published_at DESC, company_norm
                LIMIT :limit
                """).param("limit", MAX_CANDIDATE_SCAN)
                .query((row, n) -> new Candidate(row.getString("company_norm"), row.getString("company"))).list();
    }

    /** Normalised names of companies that already have a company-board source. */
    private HashSet<String> linkedCompanyNames() {
        return new HashSet<>(jdbc.sql("""
                SELECT c.name FROM catalogue.companies c
                WHERE EXISTS (SELECT 1 FROM catalogue.sources s WHERE s.company_id = c.id AND s.category = 'company_board')
                """).query(String.class).list().stream().map(Names::normalizeCompany).toList());
    }

    /** Phase two, inside the claim's transaction after the claim is locked. */
    void record(Plan plan) {
        for (String norm : plan.alreadyLinked()) {
            markChecked(norm);
        }
        Map<String, UUID> companies = null;
        for (var outcome : plan.outcomes()) {
            if (outcome.match().isEmpty()) {
                markChecked(outcome.candidate().companyNorm(), outcome.incomplete() ? "check_failed" : "no_board_found");
                continue;
            }
            if (companies == null) {
                companies = FundingFeedProcessor.companiesByName(jdbc);
            }
            link(outcome.candidate(), outcome.match().get(), companies);
        }
    }

    private void markChecked(String norm) { markChecked(norm, null); }

    private void markChecked(String norm, String status) {
        jdbc.sql("""
                UPDATE catalogue.funding_events SET board_checked_at = now(), board_check_status = :status
                WHERE company_norm = :norm AND board_slug IS NULL
                """).param("norm", norm).param("status", status).update();
    }

    private void link(Candidate candidate, BoardMatch match, Map<String, UUID> companies) {
        var company = companies.get(candidate.companyNorm());
        if (company == null) {
            String slug = Names.companySlug(candidate.company());
            if (slug.isBlank()) {
                markChecked(candidate.companyNorm());
                return;
            }
            company = jdbc.sql("""
                    INSERT INTO catalogue.companies (slug, name) VALUES (:slug, :name)
                    ON CONFLICT (slug) DO UPDATE SET slug = excluded.slug
                    RETURNING id
                    """).param("slug", slug).param("name", candidate.company()).query(UUID.class).single();
            companies.put(candidate.companyNorm(), company);
        }
        String sourceKey = match.kind() + ":" + match.slug();
        jdbc.sql("""
                INSERT INTO catalogue.sources (source_key, kind, endpoint_url, board_slug, company_id,
                    category, display_name, origin)
                VALUES (:key, :kind, :endpoint, :slug, :company, 'company_board', :name, 'funding_radar')
                ON CONFLICT (source_key) DO NOTHING
                """).param("key", sourceKey).param("kind", match.kind()).param("endpoint", BoardFinder.apiUrl(match.kind(), match.slug()))
                .param("slug", match.slug()).param("company", company).param("name", candidate.company()).update();
        record SourceRow(UUID id, UUID company) {}
        var source = jdbc.sql("SELECT id, company_id FROM catalogue.sources WHERE source_key = :key")
                .param("key", sourceKey)
                .query((row, n) -> new SourceRow(row.getObject("id", UUID.class),
                        row.getObject("company_id", UUID.class))).single();
        jdbc.sql("""
                UPDATE catalogue.funding_events SET board_kind = :kind, board_slug = :slug, company_id = :company,
                    source_id = :source, board_checked_at = now(), board_check_status = 'board_verified'
                WHERE company_norm = :norm AND board_slug IS NULL
                """).param("kind", match.kind()).param("slug", match.slug())
                .param("company", source.company() != null ? source.company() : company)
                .param("source", source.id()).param("norm", candidate.companyNorm()).update();
    }

    /** Slug guessing and board checks; every request goes through the injected fetcher. */
    static final class BoardFinder {
        private static final List<String> ORDER = List.of(AshbyAdapter.KIND, GreenhouseAdapter.KIND, LeverAdapter.KIND);
        private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|amp|lt|gt|quot|apos|nbsp);");

        private final HttpFetcher http;
        private final Map<String, SourceAdapter> adapters;

        BoardFinder(HttpFetcher http) {
            this.http = http;
            this.adapters = Map.of(AshbyAdapter.KIND, new AshbyAdapter(http), GreenhouseAdapter.KIND,
                    new GreenhouseAdapter(http), LeverAdapter.KIND, new LeverAdapter(http));
        }

        static String apiUrl(String kind, String slug) {
            return switch (kind) {
                case AshbyAdapter.KIND -> "https://api.ashbyhq.com/posting-api/job-board/" + slug + "?includeCompensation=true";
                case GreenhouseAdapter.KIND -> "https://boards-api.greenhouse.io/v1/boards/" + slug + "/jobs";
                case LeverAdapter.KIND -> "https://api.lever.co/v0/postings/" + slug + "?mode=json";
                default -> throw new IllegalArgumentException(kind);
            };
        }

        static URI pageUrl(String kind, String slug) {
            return URI.create(switch (kind) {
                case AshbyAdapter.KIND -> "https://jobs.ashbyhq.com/" + slug; // title: "Sarvam Jobs"
                case GreenhouseAdapter.KIND -> "https://job-boards.greenhouse.io/" + slug; // "Jobs at CloudSEK"
                case LeverAdapter.KIND -> "https://jobs.lever.co/" + slug; // "Meesho"
                default -> throw new IllegalArgumentException(kind);
            });
        }

        /** Throws {@link BudgetExhausted} when the deadline passes before every guess was tried. */
        Optional<BoardMatch> find(String company, Instant deadline) throws InterruptedIOException, BudgetExhausted {
            return probe(company, deadline).match();
        }

        Probe probe(String company, Instant deadline) throws InterruptedIOException, BudgetExhausted {
            boolean incomplete = false;
            for (String slug : Names.slugCandidates(company)) {
                for (String kind : ORDER) {
                    var result = inspect(company, kind, slug, deadline);
                    if (result.match().isPresent()) return result;
                    incomplete |= result.incomplete();
                }
            }
            return new Probe(Optional.empty(), incomplete);
        }

        Optional<BoardMatch> check(String company, String kind, String slug, Instant deadline)
                throws InterruptedIOException, BudgetExhausted {
            return inspect(company, kind, slug, deadline).match();
        }

        private Probe inspect(String company, String kind, String slug, Instant deadline)
                throws InterruptedIOException, BudgetExhausted {
            try {
                ensureTime(deadline);
                var postings = adapters.get(kind).fetch(new SourceRef(null, kind, slug, null));
                int india = (int) postings.stream().filter(Names::openToIndia).count();
                if (postings.isEmpty() || india == 0) {
                    return new Probe(Optional.empty(), false);
                }
                ensureTime(deadline);
                var title = pageTitle(http.get(pageUrl(kind, slug), "text/html", MAX_PAGE_BYTES));
                if (title.isEmpty() || !Names.coreName(title.get()).equals(Names.coreName(company))) {
                    return new Probe(Optional.empty(), false);
                }
                return new Probe(Optional.of(new BoardMatch(kind, slug, postings.size(), india)), false);
            } catch (InterruptedIOException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw e;
                }
                return new Probe(Optional.empty(), true);
            } catch (HttpStatusException e) {
                return new Probe(Optional.empty(), e.statusCode() != 404 && e.statusCode() != 410);
            } catch (IOException | IllegalArgumentException notThisBoard) {
                return new Probe(Optional.empty(), true);
            }
        }

        private static void ensureTime(Instant deadline) throws BudgetExhausted, InterruptedIOException {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Interrupted verifying funding boards");
            }
            if (Instant.now().isAfter(deadline)) {
                throw new BudgetExhausted();
            }
        }

        static Optional<String> pageTitle(byte[] html) {
            Matcher match = TITLE.matcher(new String(html, StandardCharsets.UTF_8));
            if (!match.find()) {
                return Optional.empty();
            }
            String title = ENTITY.matcher(match.group(1)).replaceAll(entity -> Matcher.quoteReplacement(decode(entity.group(1))));
            title = HeadlineParser.collapse(title);
            return title.isEmpty() ? Optional.empty() : Optional.of(title);
        }

        private static String decode(String entity) {
            return switch (entity) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "nbsp" -> " ";
                default -> {
                    int code = entity.startsWith("#x") ? Integer.parseInt(entity.substring(2), 16)
                            : Integer.parseInt(entity.substring(1));
                    yield Character.isValidCodePoint(code) ? new String(Character.toChars(code)) : "";
                }
            };
        }
    }

    static final class BudgetExhausted extends Exception {
        BudgetExhausted() {
            super("Funding board verification budget exhausted", null, false, false);
        }
    }
}

package dev.internradar.research;

import dev.internradar.contracts.ResearchFetchRequested;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
class ResearchConsumer {
    private static final int MAX_ATTEMPTS = 4;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Map<String, SourceAdapter> adapters;
    private final String boardKinds;
    private final FundingFeedProcessor feeds;
    private final FundingBoardVerifier verifier;
    private final JsonMapper json = JsonMapper.builder().build();

    ResearchConsumer(JdbcClient jdbc, TransactionTemplate tx, List<SourceAdapter> adapters,
                     FundingFeedProcessor feeds, FundingBoardVerifier verifier) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.adapters = adapters.stream().collect(Collectors.toUnmodifiableMap(SourceAdapter::kind, Function.identity()));
        this.boardKinds = SourceKinds.boardKinds(adapters);
        this.feeds = feeds;
        this.verifier = verifier;
    }

    /** Writes for a claimed task, applied after the claim is re-locked. {@code newer} is false for a stale window. */
    @FunctionalInterface
    private interface Result {
        void apply(boolean newer);
    }

    @KafkaListener(topics = ResearchFetchRequested.TOPIC)
    void receive(ConsumerRecord<String, String> record, Acknowledgment ack) throws IOException {
        ResearchFetchRequested request;
        UUID sourceId;
        try {
            if (record.value() == null) throw new IllegalArgumentException("Missing research request");
            request = json.readValue(record.value(), ResearchFetchRequested.class);
            if (request == null || request.version() != 1 || request.taskId() == null
                    || request.windowStart() == null || request.attempt() < 1 || request.attempt() > MAX_ATTEMPTS) {
                throw new IllegalArgumentException("Invalid research request");
            }
            sourceId = UUID.fromString(request.sourceId() == null ? "" : request.sourceId());
        } catch (IllegalArgumentException | JacksonException e) {
            tx.executeWithoutResult(status -> outbox(ResearchFetchRequested.DEAD_LETTER_TOPIC,
                    "invalid-record", Map.of("partition", record.partition(), "offset", record.offset(),
                            "errorCode", "invalid_request"), 0));
            ack.acknowledge();
            return;
        }

        UUID token = UUID.randomUUID();
        Claim claim = tx.execute(status -> claim(request, sourceId, token));
        if (claim != null) {
            try {
                Result result = run(claim);
                tx.executeWithoutResult(status -> complete(request, claim, token, result));
            } catch (IOException failure) {
                if (failure instanceof InterruptedIOException && Thread.currentThread().isInterrupted()) {
                    throw failure;
                }
                tx.executeWithoutResult(status -> fail(request, claim, token, failure));
            }
        }
        ack.acknowledge();
    }

    /** Network work for a claimed task, outside any transaction. */
    private Result run(Claim claim) throws IOException {
        var source = new SourceRef(claim.source(), claim.kind(), claim.board(), claim.endpoint());
        switch (claim.kind()) {
            case SourceKinds.FUNDING_FEED -> {
                var items = feeds.fetch(source);
                Instant fetchedAt = Instant.now();
                return newer -> feeds.record(claim.source(), items, fetchedAt);
            }
            case SourceKinds.FUNDING_BOARDS -> {
                var plan = verifier.verify();
                return newer -> verifier.record(plan);
            }
            default -> {
                var adapter = adapters.get(claim.kind());
                if (adapter == null) {
                    throw new IllegalStateException("No adapter for claimed kind " + claim.kind());
                }
                var postings = adapter.fetch(source);
                return newer -> {
                    if (newer) applySnapshot(claim, postings);
                };
            }
        }
    }

    private Claim claim(ResearchFetchRequested request, UUID sourceId, UUID token) {
        return jdbc.sql("""
                UPDATE schedule.tasks t
                SET state = 'running', claim_token = :token, last_attempt_at = clock_timestamp(),
                    lease_until = now() + CASE WHEN s.kind = 'funding_boards' THEN interval '3 minutes'
                                               ELSE interval '2 minutes' END
                FROM catalogue.sources s
                WHERE t.id = :task AND t.source_id = s.id AND s.id = :source
                    AND t.window_start = :window AND t.kind = 'research.fetch' AND
                """ + SourceKinds.ELIGIBLE + """
                    AND s.enabled AND t.enabled AND t.state = 'pending' AND t.attempt = :attempt
                    AND t.next_run_at <= now()
                RETURNING s.id, s.kind, s.board_slug, s.company_id, s.endpoint_url, t.window_start
                """).param("token", token).param("task", request.taskId()).param("source", sourceId)
                .param("window", request.windowStart().atOffset(ZoneOffset.UTC)).param("attempt", request.attempt())
                .param("boardKinds", boardKinds)
                .query((row, n) -> new Claim(row.getObject("id", UUID.class), row.getString("kind"),
                        row.getString("board_slug"), row.getObject("company_id", UUID.class),
                        row.getString("endpoint_url"), row.getObject("window_start", OffsetDateTime.class)))
                .optional().orElse(null);
    }

    private boolean lockClaim(UUID id, UUID token) {
        return jdbc.sql("""
                SELECT id FROM schedule.tasks WHERE id = :id AND claim_token = :token AND state = 'running' FOR UPDATE
                """).param("id", id).param("token", token).query(UUID.class).optional().isPresent();
    }

    private void complete(ResearchFetchRequested request, Claim claim, UUID token, Result result) {
        if (!lockClaim(request.taskId(), token)) return;
        boolean newer = jdbc.sql("""
                UPDATE catalogue.sources SET last_successful_window = :window
                WHERE id = :source AND (last_successful_window IS NULL OR last_successful_window < :window)
                """).param("source", claim.source()).param("window", claim.window()).update() == 1;
        result.apply(newer);
        if (newer) jdbc.sql("UPDATE catalogue.sources SET last_successful_at = clock_timestamp() WHERE id = :id")
                .param("id", claim.source()).update();
        jdbc.sql("""
                UPDATE schedule.tasks SET state = 'succeeded', completed_at = clock_timestamp(), claim_token = null, lease_until = null, error_code = null
                WHERE id = :id
                """).param("id", request.taskId()).update();
    }

    private void applySnapshot(Claim claim, List<Posting> postings) {
        // Advance this source's misses, then reset every sighting returned by this snapshot.
        jdbc.sql("""
                UPDATE catalogue.sightings SET consecutive_misses = LEAST(2, consecutive_misses + 1)
                WHERE source_id = :source AND consecutive_misses < 2
                """).param("source", claim.source()).update();
        for (var posting : postings) upsert(claim, posting);
        jdbc.sql("""
                UPDATE catalogue.listings l SET active = false
                WHERE l.active AND EXISTS (SELECT 1 FROM catalogue.sightings s
                    WHERE s.source_id = :source AND s.listing_id = l.id AND s.consecutive_misses >= 2)
                AND NOT EXISTS (SELECT 1 FROM catalogue.sightings s
                    WHERE s.listing_id = l.id AND s.consecutive_misses < 2)
                """).param("source", claim.source()).update();
    }

    private void upsert(Claim claim, Posting posting) {
        UUID existing = jdbc.sql("SELECT listing_id FROM catalogue.sightings WHERE source_id = :source AND external_id = :external")
                .param("source", claim.source()).param("external", posting.externalId()).query(UUID.class).optional().orElse(null);
        // Only a successful snapshot with explicit deadline evidence can replace the known deadline.
        UUID listing = jdbc.sql(existing == null ? """
                INSERT INTO catalogue.listings (company_id, canonical_url, title, location, description, posted_at, closes_at, internship_hint, remote_hint, closes_on)
                VALUES (:company, :url, :title, :location, :description, :posted, :closes, :intern, :remote, :closesOn)
                ON CONFLICT (canonical_url) DO UPDATE SET last_seen_at = now(), active = true,
                    closes_at = CASE WHEN excluded.closes_at IS NOT NULL THEN excluded.closes_at ELSE listings.closes_at END,
                    closes_on = CASE WHEN excluded.closes_at IS NOT NULL THEN excluded.closes_on ELSE listings.closes_on END
                RETURNING id
                """ : """
                UPDATE catalogue.listings SET title = :title, location = :location, description = :description,
                    posted_at = COALESCE(:posted, posted_at), closes_at = CASE WHEN :deadlineReported THEN :closes ELSE closes_at END,
                    closes_on = CASE WHEN :deadlineReported THEN :closesOn ELSE closes_on END,
                    internship_hint = :intern, remote_hint = :remote, last_seen_at = now(), active = true
                WHERE id = :id RETURNING id
                """).param("company", claim.company()).param("url", posting.canonicalUrl()).param("id", existing)
                .param("title", posting.title()).param("location", posting.location()).param("description", posting.description())
                .param("intern", posting.internshipHint()).param("remote", posting.remote())
                .param("posted", posting.postedAt() == null ? null : posting.postedAt().atOffset(ZoneOffset.UTC))
                .param("closesOn", posting.closesOn()).param("deadlineReported", posting.deadlineReported())
                .param("closes", posting.closesAt() == null ? null : posting.closesAt().atOffset(ZoneOffset.UTC))
                .query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO catalogue.sightings (source_id, external_id, listing_id, source_url, compensation)
                VALUES (:source, :external, :listing, :url, CAST(:compensation AS jsonb))
                ON CONFLICT (source_id, external_id) DO UPDATE SET
                    source_url = excluded.source_url, compensation = excluded.compensation,
                    last_seen_at = now(), consecutive_misses = 0
                """).param("source", claim.source()).param("external", posting.externalId()).param("listing", listing)
                .param("url", posting.canonicalUrl()).param("compensation", json.writeValueAsString(posting.compensation())).update();
    }

    private void fail(ResearchFetchRequested request, Claim claim, UUID token, IOException failure) {
        if (!lockClaim(request.taskId(), token)) return;
        var http = failure instanceof HttpStatusException status ? status : null;
        boolean invalidSnapshot = failure instanceof InvalidSnapshotException;
        boolean retry = request.attempt() < MAX_ATTEMPTS && !invalidSnapshot && (http == null || http.retryable());
        String errorCode = invalidSnapshot ? "source_invalid_snapshot"
                : http == null ? "source_io" : "source_http_" + http.statusCode();
        long delay = retry ? Math.max((30L << (request.attempt() - 1)) + ThreadLocalRandom.current().nextInt(15),
                http == null ? 0 : Math.min(Duration.ofDays(1).toSeconds(),
                        http.retryAfter().orElse(Duration.ZERO).toSeconds())) : 0;
        int attempt = request.attempt() + (retry ? 1 : 0);
        jdbc.sql("""
                UPDATE schedule.tasks SET state = :state, claim_token = null, lease_until = null,
                    completed_at = CASE WHEN :state = 'failed' THEN clock_timestamp() ELSE NULL END,
                    next_run_at = now() + :delay * interval '1 second', error_code = :error, attempt = :attempt WHERE id = :id
                """).param("id", request.taskId()).param("state", retry ? "pending" : "failed")
                .param("delay", delay).param("error", errorCode).param("attempt", attempt).update();
        var payload = new HashMap<String, Object>(Map.of("version", 1, "taskId", request.taskId().toString(),
                "sourceId", claim.source().toString(), "windowStart", request.windowStart().toString(), "attempt", attempt));
        if (!retry) payload.put("errorCode", errorCode);
        outbox(retry ? ResearchFetchRequested.TOPIC : ResearchFetchRequested.DEAD_LETTER_TOPIC,
                claim.source().toString(), payload, delay);
    }

    private void outbox(String topic, String key, Map<String, Object> payload, long delay) {
        jdbc.sql("""
                INSERT INTO schedule.outbox (topic, message_key, payload, available_at)
                VALUES (:topic, :key, CAST(:payload AS jsonb), now() + :delay * interval '1 second')
                """).param("topic", topic).param("key", key).param("payload", json.writeValueAsString(payload))
                .param("delay", delay).update();
    }

    private record Claim(UUID source, String kind, String board, UUID company, String endpoint, OffsetDateTime window) {}
}

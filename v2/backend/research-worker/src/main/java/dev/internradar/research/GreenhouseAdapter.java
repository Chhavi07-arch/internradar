package dev.internradar.research;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/** Greenhouse public Job Board API: {@code boards-api.greenhouse.io/v1/boards/{slug}/jobs}. */
@Component
public final class GreenhouseAdapter implements SourceAdapter {
    static final String KIND = "greenhouse";
    private static final String API_ROOT = "https://boards-api.greenhouse.io/v1/boards/";
    private static final Pattern INTERN = Pattern.compile("\\b(interns?|internships?)\\b", Pattern.CASE_INSENSITIVE);
    private static final SnapshotJson JSON = new SnapshotJson("Greenhouse");

    private final HttpFetcher http;

    public GreenhouseAdapter() {
        this(HttpFetcher.standard());
    }

    GreenhouseAdapter(HttpFetcher http) {
        this.http = http;
    }

    @Override
    public String kind() { return KIND; }

    @Override
    public List<Posting> fetch(SourceRef source) throws IOException {
        return fetch(source.boardSlug());
    }

    List<Posting> fetch(String board) throws IOException {
        SourceAdapter.requireSlug(board, "Greenhouse");
        return parseSnapshot(http.get(URI.create(API_ROOT + board + "/jobs?content=true"), "application/json"));
    }

    static List<Posting> parseSnapshot(byte[] body) throws InvalidSnapshotException {
        var root = JSON.read(body);
        var jobs = root.path("jobs");
        if (!root.isObject() || !jobs.isArray()) {
            throw JSON.invalid("expected a jobs array");
        }
        var meta = root.path("meta");
        if (!meta.isMissingNode()) {
            var total = meta.path("total");
            if (!meta.isObject() || (!total.isMissingNode()
                    && (!total.isIntegralNumber() || !total.canConvertToInt() || total.intValue() != jobs.size()))) {
                throw JSON.invalid("metadata or incomplete jobs array");
            }
        }

        var postings = new ArrayList<Posting>();
        var ids = new HashSet<String>();
        for (var job : jobs) {
            int index = postings.size();
            var id = job.path("id");
            if (!job.isObject() || !id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0) {
                throw JSON.invalidJob(index, "id");
            }
            String externalId = id.asString();
            if (!ids.add(externalId)) {
                throw JSON.invalidJob(index, "duplicate id");
            }
            String title = JSON.requiredText(job, "title", index);
            String url = JSON.requiredHttpsUrl(job, "absolute_url", index);
            var location = job.path("location");
            if (!location.isMissingNode() && !location.isNull() && !location.isObject()) {
                throw JSON.invalidJob(index, "location");
            }
            String locationName = JSON.optionalText(location, "name", index);
            Instant published = JSON.optionalTimestamp(job, "first_published", index);
            Instant updated = JSON.optionalTimestamp(job, "updated_at", index);
            var deadline = JSON.optionalDeadline(job, "application_deadline", index);
            String description = JSON.optionalText(job, "content", index);
            postings.add(new Posting(externalId, title, locationName, url, description,
                    published != null ? published : updated, deadline == null ? null : deadline.cutoff(), INTERN.matcher(title).find(),
                    Names.mentionsRemote(locationName), deadline == null ? null : deadline.date(),
                    job.has("application_deadline") && (deadline != null || job.path("application_deadline").isNull()),
                    CompensationEvidence.greenhouse(description)));
        }
        return List.copyOf(postings);
    }
}

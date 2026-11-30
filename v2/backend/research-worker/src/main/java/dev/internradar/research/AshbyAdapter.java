package dev.internradar.research;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

import org.springframework.stereotype.Component;

/** Ashby public Job Posting API: {@code api.ashbyhq.com/posting-api/job-board/{slug}}. No deadlines. */
@Component
public final class AshbyAdapter implements SourceAdapter {
    static final String KIND = "ashby";
    private static final SnapshotJson JSON = new SnapshotJson("Ashby");

    private final HttpFetcher http;

    public AshbyAdapter() {
        this(HttpFetcher.standard());
    }

    AshbyAdapter(HttpFetcher http) {
        this.http = http;
    }

    @Override
    public String kind() { return KIND; }

    @Override
    public List<Posting> fetch(SourceRef source) throws IOException {
        String slug = SourceAdapter.requireSlug(source.boardSlug(), "Ashby");
        return parseSnapshot(http.get(URI.create("https://api.ashbyhq.com/posting-api/job-board/" + slug + "?includeCompensation=true"),
                "application/json"));
    }

    static List<Posting> parseSnapshot(byte[] body) throws InvalidSnapshotException {
        var root = JSON.read(body);
        var jobs = root.path("jobs");
        if (!root.isObject() || !jobs.isArray()) {
            throw JSON.invalid("expected a jobs array");
        }
        var postings = new ArrayList<Posting>();
        var ids = new HashSet<String>();
        int index = -1;
        for (var job : jobs) {
            index++;
            if (!job.isObject()) {
                throw JSON.invalidJob(index, "job");
            }
            String id = JSON.requiredText(job, "id", index);
            if (!ids.add(id)) {
                throw JSON.invalidJob(index, "duplicate id");
            }
            String title = JSON.requiredText(job, "title", index);
            String url = JSON.requiredHttpsUrl(job, "jobUrl", index);
            var locations = new LinkedHashSet<String>();
            String primary = JSON.optionalText(job, "location", index);
            if (primary != null && !primary.isBlank()) {
                locations.add(primary.strip());
            }
            var secondary = job.path("secondaryLocations");
            if (!secondary.isMissingNode() && !secondary.isNull()) {
                if (!secondary.isArray()) {
                    throw JSON.invalidJob(index, "secondaryLocations");
                }
                for (var item : secondary) {
                    if (!item.isObject()) {
                        throw JSON.invalidJob(index, "secondaryLocations");
                    }
                    String name = JSON.optionalText(item, "location", index);
                    if (name != null && !name.isBlank()) {
                        locations.add(name.strip());
                    }
                }
            }
            var publishedAt = JSON.optionalTimestamp(job, "publishedAt", index);
            boolean remote = JSON.optionalBoolean(job, "isRemote", index, false)
                    | "remote".equalsIgnoreCase(JSON.optionalText(job, "workplaceType", index));
            boolean intern = "Intern".equals(JSON.optionalText(job, "employmentType", index));
            String description = JSON.optionalText(job, "descriptionPlain", index);
            if (!JSON.optionalBoolean(job, "isListed", index, true)) {
                continue; // validated like any other job, then left out of the snapshot
            }
            postings.add(new Posting(id, title, locations.isEmpty() ? null : String.join("; ", locations), url,
                    description, publishedAt, null, intern, remote, null, false, CompensationEvidence.ashby(job, description)));
        }
        return List.copyOf(postings);
    }
}

package dev.internradar.research;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

/** Lever public Postings API: {@code api.lever.co/v0/postings/{slug}?mode=json}. No deadlines. */
@Component
public final class LeverAdapter implements SourceAdapter {
    static final String KIND = "lever";
    private static final SnapshotJson JSON = new SnapshotJson("Lever");

    private final HttpFetcher http;

    public LeverAdapter() {
        this(HttpFetcher.standard());
    }

    LeverAdapter(HttpFetcher http) {
        this.http = http;
    }

    @Override
    public String kind() { return KIND; }

    @Override
    public List<Posting> fetch(SourceRef source) throws IOException {
        String slug = SourceAdapter.requireSlug(source.boardSlug(), "Lever");
        return parseSnapshot(http.get(URI.create("https://api.lever.co/v0/postings/" + slug + "?mode=json"),
                "application/json"));
    }

    static List<Posting> parseSnapshot(byte[] body) throws InvalidSnapshotException {
        var root = JSON.read(body);
        if (!root.isArray()) {
            throw JSON.invalid("expected a postings array");
        }
        var postings = new ArrayList<Posting>();
        var ids = new HashSet<String>();
        for (var job : root) {
            int index = postings.size();
            if (!job.isObject()) {
                throw JSON.invalidJob(index, "posting");
            }
            String id = JSON.requiredText(job, "id", index);
            if (!ids.add(id)) {
                throw JSON.invalidJob(index, "duplicate id");
            }
            String title = JSON.requiredText(job, "text", index);
            String url = JSON.requiredHttpsUrl(job, "hostedUrl", index);
            var categories = job.path("categories");
            if (!categories.isMissingNode() && !categories.isNull() && !categories.isObject()) {
                throw JSON.invalidJob(index, "categories");
            }
            String location = JSON.optionalText(categories, "location", index);
            String commitment = JSON.optionalText(categories, "commitment", index);
            var created = job.path("createdAt");
            Instant postedAt = null;
            if (!created.isMissingNode() && !created.isNull()) {
                if (!created.isIntegralNumber() || !created.canConvertToLong() || created.longValue() < 0) {
                    throw JSON.invalidJob(index, "createdAt");
                }
                postedAt = Instant.ofEpochMilli(created.longValue());
            }
            String workplace = JSON.optionalText(job, "workplaceType", index);
            String description = JSON.optionalText(job, "descriptionPlain", index);
            postings.add(new Posting(id, title, location, url, description,
                    postedAt, null,
                    commitment != null && commitment.toLowerCase(Locale.ROOT).contains("intern"),
                    "remote".equals(workplace), null, false, CompensationEvidence.lever(job, description)));
        }
        return List.copyOf(postings);
    }
}

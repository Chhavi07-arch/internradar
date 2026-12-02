package dev.internradar.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Opt-in read of public repository metadata only; does not fetch README files or persist results. */
@Component
class PortfolioGitHub {
    static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    static final int PAGE_SIZE = 30;
    static final int MAX_PAGES = 2;
    private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}");
    private static final Duration PREVIEW_TIMEOUT = Duration.ofSeconds(6);
    private final JsonMapper json;
    private final Transport transport;
    private final Duration timeout;

    @FunctionalInterface
    interface Transport {
        CompletableFuture<HttpResponse<byte[]>> send(HttpRequest request, HttpResponse.BodyHandler<byte[]> handler);
    }

    private static final class Standard {
        private static final Transport TRANSPORT = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER).proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofSeconds(3)).build()::sendAsync;
    }

    @Autowired
    PortfolioGitHub(JsonMapper json) {
        this(json, Standard.TRANSPORT, PREVIEW_TIMEOUT);
    }

    PortfolioGitHub(JsonMapper json, Transport transport, Duration timeout) {
        this.json = json;
        this.transport = transport;
        this.timeout = timeout;
    }

    Result repositories(String profileUrl) {
        var login = Portfolio.githubLogin(profileUrl);
        var repositories = new LinkedHashMap<String, Repository>();
        long started = System.nanoTime();
        try {
            for (int page = 1; page <= MAX_PAGES; page++) {
                var budget = Duration.ofNanos(timeout.toNanos() - (System.nanoTime() - started));
                if (budget.isNegative() || budget.isZero()) throw new TimeoutException();
                // Only the validated login and internally generated page number enter this fixed endpoint.
                // Never use upstream Link/Location URLs (or the submitted profile URL) for outbound requests.
                var request = HttpRequest.newBuilder(URI.create("https://api.github.com/users/" + login
                                + "/repos?type=owner&sort=updated&direction=desc&per_page=" + PAGE_SIZE + "&page=" + page))
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "InternRadar")
                        .timeout(budget).GET().build();
                var response = await(transport.send(request, PortfolioGitHub::responseBody), budget);
                switch (response.statusCode()) {
                    case 200 -> { }
                    case 404 -> throw failure(HttpStatus.NOT_FOUND, "GitHub profile not found");
                    case 403, 429 -> throw failure(HttpStatus.SERVICE_UNAVAILABLE, "GitHub preview is temporarily unavailable");
                    default -> throw failure(HttpStatus.BAD_GATEWAY, "GitHub preview request failed");
                }
                var body = json.readTree(response.body());
                if (body == null || !body.isArray() || body.size() > PAGE_SIZE) {
                    throw failure(HttpStatus.BAD_GATEWAY, "Invalid GitHub preview response");
                }
                for (var item : body) {
                    var repo = repository(item, login);
                    if (repo != null) repositories.putIfAbsent(repo.repository.toLowerCase(Locale.ROOT), repo);
                }
                if (body.size() < PAGE_SIZE) break;
            }
        } catch (TimeoutException e) {
            throw failure(HttpStatus.GATEWAY_TIMEOUT, "GitHub preview timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "GitHub preview was interrupted");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof HttpTimeoutException) {
                throw failure(HttpStatus.GATEWAY_TIMEOUT, "GitHub preview timed out");
            }
            throw failure(HttpStatus.BAD_GATEWAY, "GitHub preview request failed");
        } catch (JacksonException e) {
            throw failure(HttpStatus.BAD_GATEWAY, "Invalid GitHub preview response");
        }
        return new Result(List.copyOf(repositories.values()));
    }

    private static HttpResponse<byte[]> await(CompletableFuture<HttpResponse<byte[]>> pending, Duration budget)
            throws InterruptedException, ExecutionException, TimeoutException {
        try {
            // Await the complete bounded body, including if a peer stalls after sending headers.
            return pending.get(budget.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException | TimeoutException e) {
            pending.cancel(true);
            throw e;
        }
    }

    static HttpResponse.BodySubscriber<byte[]> responseBody(HttpResponse.ResponseInfo info) {
        if (info.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_RESPONSE_BYTES) {
            throw new UncheckedIOException(new IOException("GitHub response exceeds byte limit"));
        }
        return HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofByteArray(), MAX_RESPONSE_BYTES);
    }

    private static Repository repository(JsonNode item, String login) {
        if (item == null || !item.isObject() || !item.path("private").isBoolean() || item.path("private").asBoolean()
                || !item.path("fork").isBoolean()) return null;
        String name = string(item.path("full_name"), 140);
        if (name == null || !REPOSITORY.matcher(name).matches()
                || !name.substring(0, name.indexOf('/')).equalsIgnoreCase(login)
                || name.endsWith("/.") || name.endsWith("/..")) return null;
        var topics = new ArrayList<String>();
        if (item.path("topics").isArray()) {
            for (var node : item.path("topics")) {
                var topic = string(node, 80);
                if (topic != null) topics.add(topic);
                if (topics.size() == 20) break;
            }
        }
        return new Repository(name, "https://github.com/" + name, item.path("fork").asBoolean(),
                string(item.path("description"), 500), List.copyOf(topics), string(item.path("language"), 80));
    }

    private static String string(JsonNode node, int max) {
        if (!node.isString()) return null;
        var text = node.asString().strip();
        return text.isEmpty() || text.length() > max ? null : text;
    }

    private static ResponseStatusException failure(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    record Result(List<Repository> repositories) {}
    record Repository(String repository, String url, boolean fork, String description, List<String> topics, String language) {}
}

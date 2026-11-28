package dev.internradar.research;

import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** Serves canned responses by exact URI and records every request; unknown URIs answer 404. */
final class FixtureTransport implements HttpFetcher.Transport {
    record Reply(int status, Map<String, List<String>> headers, byte[] body) {}

    private final Map<URI, Reply> replies = new ConcurrentHashMap<>();
    private Function<URI, Reply> fallback = uri -> new Reply(404, Map.of(), new byte[0]);
    final List<HttpRequest> requests = new CopyOnWriteArrayList<>();

    FixtureTransport ok(String uri, String body) {
        replies.put(URI.create(uri), new Reply(200, Map.of(), body.getBytes(StandardCharsets.UTF_8)));
        return this;
    }

    FixtureTransport status(String uri, int status, Map<String, List<String>> headers) {
        replies.put(URI.create(uri), new Reply(status, headers, new byte[0]));
        return this;
    }

    FixtureTransport otherwise(Function<URI, Reply> fallback) {
        this.fallback = fallback;
        return this;
    }

    HttpFetcher fetcher() {
        return new HttpFetcher(this, Duration.ofSeconds(5));
    }

    List<URI> uris() {
        return requests.stream().map(HttpRequest::uri).toList();
    }

    @Override
    public CompletableFuture<HttpResponse<byte[]>> send(HttpRequest request, HttpResponse.BodyHandler<byte[]> handler) {
        requests.add(request);
        var reply = replies.getOrDefault(request.uri(), null);
        if (reply == null) reply = fallback.apply(request.uri());
        var info = new Info(reply.status(), HttpHeaders.of(reply.headers(), (name, value) -> true));
        try {
            handler.apply(info); // enforces status and size checks exactly like the real client
        } catch (UncheckedIOException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
        return CompletableFuture.completedFuture(new Response(request, info, reply.body()));
    }

    private record Info(int statusCode, HttpHeaders headers) implements HttpResponse.ResponseInfo {
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }

    private record Response(HttpRequest request, Info info, byte[] body) implements HttpResponse<byte[]> {
        @Override public int statusCode() { return info.statusCode(); }
        @Override public Optional<HttpResponse<byte[]>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return info.headers(); }
        @Override public Optional<javax.net.ssl.SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }
}

package dev.internradar.research;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Bounded HTTP GET shared by every source: no redirects, no proxy, a connect timeout, a deadline
 * for the whole body, and a response-size cap enforced from the headers and while streaming.
 */
final class HttpFetcher {
    static final String USER_AGENT = "InternRadar/0.1 (+https://github.com/Chhavi07-arch/internradar)";
    // Large boards with descriptions approach 10 MB; keep a fixed bound well above that.
    static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    @FunctionalInterface
    interface Transport {
        CompletableFuture<HttpResponse<byte[]>> send(HttpRequest request, HttpResponse.BodyHandler<byte[]> handler);
    }

    private static final class Standard {
        private static final Transport TRANSPORT = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .build()::sendAsync;
    }

    private final Transport transport;
    private final Duration requestTimeout;

    HttpFetcher(Transport transport, Duration requestTimeout) {
        this.transport = transport;
        this.requestTimeout = requestTimeout;
    }

    /** The process-wide client with the default request timeout. */
    static HttpFetcher standard() {
        return new HttpFetcher(Standard.TRANSPORT, REQUEST_TIMEOUT);
    }

    HttpFetcher withTimeout(Duration timeout) {
        return new HttpFetcher(transport, timeout);
    }

    byte[] get(URI uri, String accept) throws IOException {
        return get(uri, accept, MAX_RESPONSE_BYTES);
    }

    byte[] get(URI uri, String accept, int maxBytes) throws IOException {
        var request = HttpRequest.newBuilder(uri)
                .timeout(requestTimeout)
                .header("Accept", accept)
                .header("User-Agent", USER_AGENT)
                .GET().build();
        var response = transport.send(request, info -> responseBody(info, maxBytes));
        try {
            // Bound time waiting for the entire body, not just for the response headers.
            return response.get(requestTimeout.toNanos(), TimeUnit.NANOSECONDS).body();
        } catch (TimeoutException e) {
            response.cancel(true);
            throw new HttpTimeoutException("Response from " + uri.getHost() + " timed out");
        } catch (InterruptedException e) {
            response.cancel(true);
            Thread.currentThread().interrupt();
            var interrupted = new InterruptedIOException("Interrupted fetching " + uri.getHost());
            interrupted.initCause(e);
            throw interrupted;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof UncheckedIOException io) {
                throw io.getCause();
            }
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            throw new IOException("Request to " + uri.getHost() + " failed", e.getCause());
        }
    }

    static HttpResponse.BodySubscriber<byte[]> responseBody(HttpResponse.ResponseInfo response) {
        return responseBody(response, MAX_RESPONSE_BYTES);
    }

    static HttpResponse.BodySubscriber<byte[]> responseBody(HttpResponse.ResponseInfo response, int maxBytes) {
        if (response.statusCode() != 200) {
            var retryAfter = response.headers().firstValue("Retry-After")
                    .flatMap(value -> parseRetryAfter(value, Instant.now()));
            var location = response.statusCode() / 100 == 3 ? response.headers().firstValue("Location") : Optional.<String>empty();
            // Fail from the headers without downloading a redirect or error body.
            throw new UncheckedIOException(new HttpStatusException(response.statusCode(), retryAfter, location));
        }
        if (response.headers().firstValueAsLong("Content-Length").orElse(0) > maxBytes) {
            throw new UncheckedIOException(new InvalidSnapshotException("Response exceeds size limit"));
        }
        return HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofByteArray(), maxBytes);
    }

    static Optional<Duration> parseRetryAfter(String header, Instant now) {
        String value = header.strip();
        try {
            if (value.matches("[0-9]+")) {
                return Optional.of(Duration.ofSeconds(Long.parseLong(value)));
            }
            var date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return Optional.of(date.isAfter(now) ? Duration.between(now, date) : Duration.ZERO);
        } catch (NumberFormatException | DateTimeParseException e) {
            return Optional.empty();
        }
    }
}

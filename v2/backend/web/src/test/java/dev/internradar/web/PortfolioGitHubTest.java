package dev.internradar.web;

import java.io.UncheckedIOException;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PortfolioGitHubTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void requestUsesFixedPublicApiAndReturnsOnlySafePublicMetadata() {
        var importer = new PortfolioGitHub(json, (request, handler) -> {
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.uri().toString()).isEqualTo("https://api.github.com/users/octocat/repos"
                    + "?type=owner&sort=updated&direction=desc&per_page=30&page=1");
            assertThat(request.headers().firstValue("Authorization")).isEmpty();
            assertThat(request.headers().firstValue("Cookie")).isEmpty();
            assertThat(request.headers().firstValue("X-GitHub-Api-Version")).contains("2022-11-28");
            return response(200, """
                    [{"full_name":"Octocat/project","html_url":"https://elsewhere.test/","private":false,"fork":true,
                      "description":"An example","topics":["test"],"language":"Java"},
                     {"full_name":"octocat/private","private":true,"fork":false},
                     {"full_name":"Other/fork","private":false,"fork":false},
                     {"full_name":"Octocat/..","private":false,"fork":false},
                     {"full_name":"Octocat/missing","fork":false}]
                    """);
        }, Duration.ofSeconds(1));
        assertThat(importer.repositories("https://www.github.com/octocat/").repositories()).containsExactly(
                new PortfolioGitHub.Repository("Octocat/project", "https://github.com/Octocat/project", true,
                        "An example", List.of("test"), "Java"));
    }

    @Test
    void profileValidationRejectsNonProfilesBeforeCallingTransport() {
        var importer = new PortfolioGitHub(json, (request, handler) -> { throw new AssertionError(request); },
                Duration.ofSeconds(1));
        for (String input : List.of("http://github.com/octocat", "https://github.com.evil.test/octocat",
                "https://github.com@evil.test/octocat", "https://user@github.com/octocat", "https://github.com:443/octocat",
                "https://github.com/octocat/repo", "https://github.com/octocat%2Frepo", "https://github.com/octocat?q=1",
                "https://github.com/octocat#header", "https://github.com/", "https://github.com/" + "a".repeat(40))) {
            status(400, () -> importer.repositories(input));
        }
    }

    @Test
    void boundsPaginationRegardlessOfLinkHeaderAndDeduplicatesResults() {
        var requests = new ArrayList<HttpRequest>();
        String page = IntStream.range(0, PortfolioGitHub.PAGE_SIZE).mapToObj(i ->
                "{\"full_name\":\"octocat/project-" + i + "\",\"private\":false,\"fork\":false}")
                .collect(Collectors.joining(",", "[", "]"));
        var importer = new PortfolioGitHub(json, (request, handler) -> {
            requests.add(request);
            return response(200, page);
        }, Duration.ofSeconds(1));
        assertThat(importer.repositories("https://github.com/octocat").repositories()).hasSize(PortfolioGitHub.PAGE_SIZE);
        assertThat(requests).hasSize(PortfolioGitHub.MAX_PAGES);
        assertThat(requests.getLast().uri().getQuery()).endsWith("&page=2");
        assertThat(requests).allMatch(request -> request.uri().getHost().equals("api.github.com"));
    }

    @Test
    void handlesUpstreamErrorsWithoutRetryAndCancelsStalledResponse() {
        for (var entry : Map.of(301, 502, 404, 404, 403, 503, 429, 503, 500, 502).entrySet()) {
            var requests = new ArrayList<HttpRequest>();
            var importer = new PortfolioGitHub(json, (request, handler) -> {
                requests.add(request);
                return response(entry.getKey(), "");
            }, Duration.ofSeconds(1));
            status(entry.getValue(), () -> importer.repositories("https://github.com/octocat"));
            assertThat(requests).hasSize(1);
        }
        var stalled = new CompletableFuture<HttpResponse<byte[]>>();
        var importer = new PortfolioGitHub(json, (request, handler) -> stalled, Duration.ofMillis(50));
        status(504, () -> importer.repositories("https://github.com/octocat"));
        assertThat(stalled.isCancelled()).isTrue();
    }

    @Test
    void enforcesByteLimitWithOrWithoutContentLength() {
        var info = mock(HttpResponse.ResponseInfo.class);
        when(info.headers()).thenReturn(HttpHeaders.of(Map.of("Content-Length",
                List.of(Integer.toString(PortfolioGitHub.MAX_RESPONSE_BYTES + 1))), (name, value) -> true));
        assertThatThrownBy(() -> PortfolioGitHub.responseBody(info)).isInstanceOf(UncheckedIOException.class);

        when(info.headers()).thenReturn(HttpHeaders.of(Map.of(), (name, value) -> true));
        var body = PortfolioGitHub.responseBody(info);
        var subscription = mock(Flow.Subscription.class);
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.allocate(PortfolioGitHub.MAX_RESPONSE_BYTES + 1)));
        assertThat(body.getBody().toCompletableFuture()).hasFailed();
        verify(subscription).cancel();
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<HttpResponse<byte[]>> response(int status, String body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(
                "Link", List.of("<https://elsewhere.test/>; rel=\"next\""),
                "Location", List.of("https://elsewhere.test/")), (name, value) -> true));
        return CompletableFuture.completedFuture(response);
    }

    private static void status(int status, ThrowableAssert.ThrowingCallable operation) {
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(operation)
                .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(status));
    }
}

package com.modernizer.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicReference;

/** Anonymous HTTPS only; redirects are never followed. The response body is bounded and timed. */
final class BoundedGithubHttp {
    private static final Set<String> HOSTS = Set.of("api.github.com", "codeload.github.com");
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(ProxySelector.of(null))
            .build();

    byte[] get(URI uri, int limit) throws IOException, InterruptedException {
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || !HOSTS.contains(uri.getHost())
                || uri.getPort() != -1 || uri.getUserInfo() != null || uri.getFragment() != null || limit <= 0)
            throw new IOException("Unapproved GitHub endpoint.");
        var request = HttpRequest.newBuilder(uri)
                .header("User-Agent", "Legacy-Java-Modernizer")
                .header("Accept", "api.github.com".equals(uri.getHost()) ? "application/vnd.github+json" : "application/zip")
                .timeout(Duration.ofSeconds(45)).GET().build();
        var subscriber = new AtomicReference<LimitedBody>();
        var response = client.sendAsync(request, info -> {
            var body = new LimitedBody(limit);
            subscriber.set(body);
            if (info.statusCode() != 200 || info.headers().firstValueAsLong("Content-Length").orElse(0) > limit)
                body.reject("GitHub returned an unavailable or oversized response.");
            return body;
        });
        try {
            return response.get(45, TimeUnit.SECONDS).body();
        } catch (InterruptedException e) {
            throw e;
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("GitHub request failed, expired or exceeded its limit.", e);
        } finally {
            if (!response.isDone()) {
                var body = subscriber.get();
                if (body != null) body.reject("GitHub request cancelled.");
                response.cancel(true);
            }
        }
    }

    static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        LimitedBody(int limit) { this.limit = limit; }

        @Override public CompletionStage<byte[]> getBody() { return result; }

        @Override public synchronized void onSubscribe(Flow.Subscription value) {
            subscription = value;
            if (result.isDone()) value.cancel(); else value.request(1);
        }

        @Override public synchronized void onNext(List<ByteBuffer> items) {
            if (result.isDone()) return;
            for (ByteBuffer item : items) {
                if (item.remaining() > limit - bytes.size()) {
                    reject("GitHub response exceeds byte limit.");
                    return;
                }
                byte[] copy = new byte[item.remaining()];
                item.get(copy);
                bytes.writeBytes(copy);
            }
            subscription.request(1);
        }

        @Override public synchronized void onComplete() {
            if (!result.isDone()) result.complete(bytes.toByteArray());
        }

        @Override public synchronized void onError(Throwable error) { result.completeExceptionally(error); }

        synchronized void reject(String reason) {
            result.completeExceptionally(new IOException(reason));
            if (subscription != null) subscription.cancel();
        }
    }
}

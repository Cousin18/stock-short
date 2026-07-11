package com.example.stocks.crawler;

import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class CrawlerHttpClient {
    private static final System.Logger LOG = System.getLogger(CrawlerHttpClient.class.getName());
    private final WebClient client;
    private final Duration minimumDelay;
    private final Duration requestTimeout;
    private final int retries;
    private final int failureThreshold;
    private final Duration cooldown;
    private final AtomicLong nextRequestAt = new AtomicLong();
    private final AtomicLong blockedUntil = new AtomicLong();
    private final AtomicInteger consecutiveFailures = new AtomicInteger();

    public CrawlerHttpClient(WebClient client, Duration minimumDelay, int retries) {
        this(client, minimumDelay, Duration.ofSeconds(15), retries, 4, Duration.ofSeconds(90));
    }

    CrawlerHttpClient(WebClient client, Duration minimumDelay, Duration requestTimeout, int retries,
                      int failureThreshold, Duration cooldown) {
        this.client = client;
        this.minimumDelay = minimumDelay;
        this.requestTimeout = requestTimeout;
        this.retries = retries;
        this.failureThreshold = failureThreshold;
        this.cooldown = cooldown;
    }

    public Mono<byte[]> get(String uri) {
        Mono<byte[]> request = Mono.defer(() -> awaitPermit().then(client.get().uri(uri).exchangeToMono(response -> {
            var status = response.statusCode().value();
            if (status >= 200 && status < 300) return response.bodyToMono(byte[].class);
            return response.bodyToMono(String.class).defaultIfEmpty("")
                    .flatMap(body -> Mono.error(new HttpStatusException(status, body)));
        }).timeout(requestTimeout)));
        if (retries > 0) {
            var initialBackoff = Duration.ofMillis(Math.max(250, minimumDelay.toMillis()));
            request = request.retryWhen(Retry.backoff(retries, initialBackoff)
                    .maxBackoff(Duration.ofSeconds(30)).jitter(0.5)
                    .filter(CrawlerRetryPolicy::isRetryable)
                    .doBeforeRetry(signal -> recordFailure(signal.failure())));
        }
        return request.doOnSuccess(value -> consecutiveFailures.set(0)).doOnError(this::recordFailure);
    }

    private Mono<Void> awaitPermit() {
        long waitMillis;
        synchronized (nextRequestAt) {
            var now = System.currentTimeMillis();
            var earliest = Math.max(now, Math.max(nextRequestAt.get(), blockedUntil.get()));
            var base = minimumDelay.toMillis();
            var jitter = base == 0 ? 0 : ThreadLocalRandom.current().nextLong(base / 2 + 1);
            nextRequestAt.set(earliest + base + jitter);
            waitMillis = earliest - now;
        }
        return waitMillis <= 0 ? Mono.empty() : Mono.delay(Duration.ofMillis(waitMillis)).then();
    }

    private void recordFailure(Throwable error) {
        if (!CrawlerRetryPolicy.isRetryable(error)) return;
        if (consecutiveFailures.incrementAndGet() < failureThreshold) return;
        var until = blockedUntil.accumulateAndGet(System.currentTimeMillis() + cooldown.toMillis(), Math::max);
        LOG.log(System.Logger.Level.WARNING, "连续网络失败，东方财富请求冷却至 {0}",
                java.time.Instant.ofEpochMilli(until));
    }
}

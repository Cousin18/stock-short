package com.example.stocks.crawler;

import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;

public final class CrawlerHttpClient {
    private final WebClient client;
    private final Duration minimumDelay;
    private final int retries;

    public CrawlerHttpClient(WebClient client, Duration minimumDelay, int retries) {
        this.client = client;
        this.minimumDelay = minimumDelay;
        this.retries = retries;
    }

    public Mono<byte[]> get(String uri) {
        return Mono.delay(minimumDelay).then(client.get().uri(uri).exchangeToMono(response -> {
            var status = response.statusCode().value();
            if (status >= 200 && status < 300) return response.bodyToMono(byte[].class);
            return response.bodyToMono(String.class).defaultIfEmpty("")
                    .flatMap(body -> Mono.error(new HttpStatusException(status, body)));
        })).retryWhen(Retry.backoff(retries, Duration.ofMillis(250)).filter(CrawlerRetryPolicy::isRetryable));
    }
}

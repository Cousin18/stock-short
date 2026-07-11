package com.example.stocks.crawler;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.http.HttpTimeoutException;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrawlerInfrastructureTest {
    @Test
    void spacesConcurrentRequestsThroughOneGlobalGate() {
        var starts = new CopyOnWriteArrayList<Long>();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            starts.add(System.nanoTime());
            return Mono.just(ClientResponse.create(HttpStatus.OK).body("ok").build());
        }).build();
        var client = new CrawlerHttpClient(webClient, Duration.ofMillis(80), Duration.ofSeconds(1),
                0, 2, Duration.ofMillis(100));

        Mono.when(client.get("/one"), client.get("/two")).block();

        assertEquals(2, starts.size());
        assertTrue(Duration.ofNanos(Math.abs(starts.get(1) - starts.get(0))).toMillis() >= 70);
    }

    @Test
    void coolsDownAfterConsecutiveFailures() {
        var calls = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            if (calls.getAndIncrement() == 0) return Mono.error(new IOException("connection reset"));
            return Mono.just(ClientResponse.create(HttpStatus.OK).body("ok").build());
        }).build();
        var client = new CrawlerHttpClient(webClient, Duration.ZERO, Duration.ofSeconds(1),
                0, 1, Duration.ofMillis(100));

        try { client.get("/failed").block(); } catch (RuntimeException ignored) {}
        var started = System.nanoTime();
        client.get("/after-cooldown").block();

        assertTrue(Duration.ofNanos(System.nanoTime() - started).toMillis() >= 90);
    }

    @Test
    void archivesAndRestoresRawPayload() throws Exception {
        var root = Files.createTempDirectory("raw-archive-test");
        var archive = new GzipRawArchive(root);
        var stored = archive.store("SOURCE_A", "daily", "batch-1", "原始响应".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("原始响应", new String(archive.read(stored.path()), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(64, stored.sha256().length());
    }

    @Test
    void onlyRetriesTransientFailures() {
        assertTrue(CrawlerRetryPolicy.isRetryable(new HttpTimeoutException("timeout")));
        assertTrue(CrawlerRetryPolicy.isRetryable(new HttpStatusException(429, "limited")));
        assertTrue(CrawlerRetryPolicy.isRetryable(new HttpStatusException(503, "down")));
        assertFalse(CrawlerRetryPolicy.isRetryable(new HttpStatusException(403, "forbidden")));
    }
}

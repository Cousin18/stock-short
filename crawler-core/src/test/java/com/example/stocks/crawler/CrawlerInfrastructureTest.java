package com.example.stocks.crawler;

import org.junit.jupiter.api.Test;

import java.net.http.HttpTimeoutException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrawlerInfrastructureTest {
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

package com.example.stocks.crawler;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

public final class CrawlerRetryPolicy {
    private CrawlerRetryPolicy() {}

    public static boolean isRetryable(Throwable error) {
        if (error instanceof IOException) return true;
        if (error instanceof TimeoutException) return true;
        if (error instanceof HttpStatusException status) {
            return status.status() == 429 || status.status() >= 500;
        }
        var msg = error.getMessage();
        if (msg != null) {
            var lower = msg.toLowerCase();
            if (lower.contains("connection") && (lower.contains("close") || lower.contains("reset") || lower.contains("refused"))) return true;
            if (lower.contains("premature") && lower.contains("close")) return true;
            if (lower.contains("ssl") && lower.contains("handshake")) return true;
        }
        if (error.getCause() != null && error.getCause() != error) return isRetryable(error.getCause());
        return false;
    }
}

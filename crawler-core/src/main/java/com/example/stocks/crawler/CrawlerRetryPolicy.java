package com.example.stocks.crawler;

import java.io.IOException;

public final class CrawlerRetryPolicy {
    private CrawlerRetryPolicy() {}

    public static boolean isRetryable(Throwable error) {
        if (error instanceof IOException) return true;
        return error instanceof HttpStatusException status && (status.status() == 429 || status.status() >= 500);
    }
}

package com.example.stocks.domain;

import java.time.Instant;
import java.time.LocalDate;

public record DatasetBatch(long id, String version, LocalDate tradeDate, BatchStatus status,
                           int expectedCount, int actualCount, Instant createdAt) {}

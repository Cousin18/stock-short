package com.example.stocks.domain;

import java.time.Instant;
import java.time.LocalDate;

public record AnalysisRun(long id, LocalDate tradeDate, String datasetVersion, String strategyVersion,
                          String configHash, String configSnapshot, AnalysisRunStatus status,
                          String errorMessage, Instant createdAt, Instant completedAt) {
}

package com.example.stocks.domain;

import java.util.Map;

public record ScreeningResult(long runId, long securityId, String symbol, String name, double score,
                              int rank, Map<String, Double> factors, String reasons) {}

package com.example.stocks.analysis;

public record AnalysisConfig(int historyBars, int topN, int parallelism, double minimumAverageAmount) {
    public AnalysisConfig {
        if (historyBars < 20 || topN < 1 || parallelism < 1 || minimumAverageAmount < 0) {
            throw new IllegalArgumentException("invalid analysis configuration");
        }
    }
}

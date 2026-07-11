package com.example.stocks.ta4j;

public record BacktestResult(int firstEntryIndex, int firstExitIndex, int trades, double totalReturn,
                             double maximumDrawdown, double winRate, double averageHoldingBars,
                             double rejectedSignalRate) {}

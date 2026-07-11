package com.example.stocks.ta4j;

import com.example.stocks.domain.DailyBar;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Ta4jScreeningEngineTest {
    @Test
    void scoresTrendingLiquidSeries() {
        var result = new Ta4jScreeningEngine().analyze(trendingBars(80));
        assertTrue(result.candidate());
        assertEquals(java.util.Set.of("trend", "momentum", "macd", "volume", "volatility", "rsi", "breakout", "liquidity", "drawdown", "limitRisk"),
                result.factors().keySet());
        assertTrue(result.factors().values().stream().allMatch(Double::isFinite));
    }

    @Test
    void rejectsStockClosingNearMainBoardLimitUp() {
        var bars = new ArrayList<>(trendingBars(80));
        var previous = bars.get(78).close();
        var close = previous.multiply(BigDecimal.valueOf(1.1));
        bars.set(79, new DailyBar(1, bars.get(79).tradeDate(), previous, close, previous, close,
                5_000_000, close.multiply(BigDecimal.valueOf(5_000_000)), "TEST", 1));
        assertTrue(!new Ta4jScreeningEngine().analyze(bars).candidate());
    }

    @Test
    void backtestExecutesCloseSignalAtNextOpen() {
        var result = new Ta4jScreeningEngine().backtestAlwaysEnterAndExit(trendingBars(8));
        assertEquals(1, result.firstEntryIndex());
        assertEquals(2, result.firstExitIndex());
    }

    private static java.util.List<DailyBar> trendingBars(int count) {
        var bars = new ArrayList<DailyBar>();
        var start = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < count; i++) {
            var close = BigDecimal.valueOf(10 + i * 0.2);
            bars.add(new DailyBar(1, start.plusDays(i), close.subtract(BigDecimal.valueOf(0.1)),
                    close.add(BigDecimal.valueOf(0.2)), close.subtract(BigDecimal.valueOf(0.2)), close,
                    1_000_000L + i * 50_000L, close.multiply(BigDecimal.valueOf(1_000_000L)), "TEST", 1));
        }
        return bars;
    }
}

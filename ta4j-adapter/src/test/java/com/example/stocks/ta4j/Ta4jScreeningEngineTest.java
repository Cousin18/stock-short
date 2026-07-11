package com.example.stocks.ta4j;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.PriceMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Ta4jScreeningEngineTest {
    @Test
    void rejectsMixedPriceModes() {
        var date = LocalDate.of(2026, 7, 10);
        var raw = new DailyBar(1, date.minusDays(1), BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.TEN, BigDecimal.TEN, 100, BigDecimal.valueOf(1000), "TEST", 1);
        var adjusted = new DailyBar(1, date, BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.TEN, BigDecimal.TEN, 100, BigDecimal.valueOf(1000), "TEST", 1,
                null, null, null, PriceMode.FORWARD_ADJUSTED);

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Ta4jScreeningEngine().series(java.util.List.of(raw, adjusted)));
    }
    @Test
    void scoresTrendingLiquidSeries() {
        var result = new Ta4jScreeningEngine().analyze(trendingBars(80));
        assertTrue(result.candidate());
        assertEquals(java.util.Set.of("trend", "momentum", "macd", "volume", "volatility", "rsi", "breakout", "liquidity", "drawdown", "limitRisk",
                        "ma20BiasRisk", "upStreakRisk", "pullbackRisk", "stagnationRisk", "macdDecayRisk", "tailRisk",
                        "turnoverPulse", "turnoverPersistence", "turnoverAcceleration", "turnoverPriceQuality",
                        "capitalParticipation", "smallCapVolatilityRisk"),
                result.factors().keySet());
        assertTrue(result.factors().values().stream().allMatch(Double::isFinite));
    }

    @Test
    void penalizesUninterruptedRiseMoreThanSeriesWithNormalPullback() {
        var straight = trendingBars(80);
        var pulledBack = new ArrayList<>(straight);
        var original = pulledBack.get(75);
        var close = pulledBack.get(74).close().multiply(BigDecimal.valueOf(.97));
        pulledBack.set(75, new DailyBar(1, original.tradeDate(), close, close, close, close, original.volume(),
                original.amount(), "TEST", 1, original.turnoverRate(), original.totalMarketCap(), original.circulatingMarketCap()));
        var engine = new Ta4jScreeningEngine();
        assertTrue(engine.analyze(pulledBack).factors().get("upStreakRisk") > engine.analyze(straight).factors().get("upStreakRisk"));
    }

    @Test
    void usesCurrentMarketCapBeforeTurnoverHistoryIsComplete() {
        var bars = new ArrayList<>(trendingBars(80));
        for (int i = 0; i < 79; i++) {
            var b = bars.get(i);
            bars.set(i, new DailyBar(b.securityId(), b.tradeDate(), b.open(), b.high(), b.low(), b.close(), b.volume(), b.amount(), "TEST", 1));
        }
        var factors = new Ta4jScreeningEngine().analyze(bars).factors();
        assertTrue(factors.containsKey("capitalParticipation"));
        assertTrue(!factors.containsKey("turnoverPulse"));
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

    private static java.util.List<DailyBar> trendingBars(int count) {
        var bars = new ArrayList<DailyBar>();
        var start = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < count; i++) {
            var close = BigDecimal.valueOf(10 + i * 0.2);
            bars.add(new DailyBar(1, start.plusDays(i), close.subtract(BigDecimal.valueOf(0.1)),
                    close.add(BigDecimal.valueOf(0.2)), close.subtract(BigDecimal.valueOf(0.2)), close,
                    1_000_000L + i * 50_000L, close.multiply(BigDecimal.valueOf(1_000_000L)), "TEST", 1,
                    BigDecimal.valueOf(2 + i * .01), BigDecimal.valueOf(30_000_000_000L), BigDecimal.valueOf(20_000_000_000L)));
        }
        return bars;
    }
}

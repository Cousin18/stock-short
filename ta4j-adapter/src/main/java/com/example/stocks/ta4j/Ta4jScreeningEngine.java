package com.example.stocks.ta4j;

import com.example.stocks.domain.DailyBar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.ROCIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;

public final class Ta4jScreeningEngine {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    public ScreeningSignal analyze(List<DailyBar> bars) {
        if (bars.size() < 30) return new ScreeningSignal(false, java.util.Map.of(), "历史数据不足30根");
        var series = series(bars);
        var close = new ClosePriceIndicator(series);
        var volume = new VolumeIndicator(series);
        var sma5 = new SMAIndicator(close, 5);
        var sma10 = new SMAIndicator(close, 10);
        var sma20 = new SMAIndicator(close, 20);
        var volume10 = new SMAIndicator(volume, 10);
        var roc10 = new ROCIndicator(close, 10);
        var rsi6 = new RSIIndicator(close, 6);
        var atr10 = new ATRIndicator(series, 10);
        var macdHistogram = new MACDIndicator(close, 12, 26).getHistogram(9);
        var high20 = new HighestValueIndicator(close, 20);
        var end = series.getEndIndex();
        var trend = sma5.getValue(end).minus(sma20.getValue(end)).dividedBy(sma20.getValue(end)).doubleValue();
        var momentum = roc10.getValue(end).doubleValue();
        var volumeRatio = volume.getValue(end).dividedBy(volume10.getValue(end)).doubleValue();
        var dailyChange = close.getValue(end).dividedBy(close.getValue(end - 1)).doubleValue() - 1;
        var openingGap = series.getBar(end).getOpenPrice().dividedBy(close.getValue(end - 1)).doubleValue() - 1;
        var roc3 = close.getValue(end).dividedBy(close.getValue(end - 3)).doubleValue() - 1;
        var atrRatio = atr10.getValue(end).dividedBy(close.getValue(end)).doubleValue();
        var ma20Bias = close.getValue(end).dividedBy(sma20.getValue(end)).doubleValue() - 1;
        var factors = new LinkedHashMap<String, Double>();
        factors.put("trend", trend);
        factors.put("momentum", momentum);
        factors.put("macd", macdHistogram.getValue(end).dividedBy(close.getValue(end)).doubleValue());
        factors.put("volume", volumeRatio - 1);
        factors.put("volatility", -atr10.getValue(end).dividedBy(close.getValue(end)).doubleValue());
        factors.put("rsi", -Math.abs(rsi6.getValue(end).doubleValue() - 60));
        factors.put("breakout", close.getValue(end).dividedBy(high20.getValue(end)).doubleValue() - 1);
        factors.put("liquidity", Math.log10(bars.stream().skip(Math.max(0, bars.size() - 20L))
                .mapToDouble(bar -> bar.amount().doubleValue()).average().orElse(1)));
        factors.put("drawdown", -maximumCloseDrawdown(bars));
        factors.put("limitRisk", -Math.abs(openingGap) - Math.max(0, dailyChange - .07) * 2);
        factors.put("ma20BiasRisk", -Math.abs(ma20Bias));
        factors.put("upStreakRisk", -(double) upStreak(bars));
        factors.put("pullbackRisk", -Math.abs(maximumCloseDrawdown(bars, 10) - .04));
        factors.put("stagnationRisk", volumeRatio > 1.5 && Math.abs(roc3) < .01 ? -volumeRatio : 0);
        factors.put("macdDecayRisk", macdHistogram.getValue(end).minus(macdHistogram.getValue(end - 1))
                .dividedBy(close.getValue(end)).doubleValue());
        factors.put("tailRisk", -(atrRatio + downsideVolatility(bars, 10) + maximumOpeningGap(bars, 5)));
        turnoverFactors(bars, factors, roc3, atrRatio);
        var candidate = close.getValue(end).isGreaterThan(sma10.getValue(end)) && trend > 0 && momentum > 0
                && volumeRatio > 1 && dailyChange < .095 && ma20Bias < .15;
        return new ScreeningSignal(candidate, factors, candidate ? "短期趋势向上、动量为正且成交量高于10日均量" : "趋势、动量或量价条件未满足");
    }

    private static double maximumCloseDrawdown(List<DailyBar> bars) {
        return maximumCloseDrawdown(bars, 20);
    }

    private static double maximumCloseDrawdown(List<DailyBar> bars, int count) {
        double peak = 0, drawdown = 0;
        for (var bar : bars.subList(Math.max(0, bars.size() - count), bars.size())) {
            var close = bar.close().doubleValue();
            peak = Math.max(peak, close);
            drawdown = Math.max(drawdown, (peak - close) / peak);
        }
        return drawdown;
    }

    private static int upStreak(List<DailyBar> bars) {
        int result = 0;
        for (int i = bars.size() - 1; i > 0 && bars.get(i).close().compareTo(bars.get(i - 1).close()) > 0; i--) result++;
        return result;
    }

    private static double downsideVolatility(List<DailyBar> bars, int count) {
        double sum = 0; int samples = 0;
        for (int i = Math.max(1, bars.size() - count); i < bars.size(); i++) {
            var change = bars.get(i).close().doubleValue() / bars.get(i - 1).close().doubleValue() - 1;
            if (change < 0) { sum += change * change; samples++; }
        }
        return samples == 0 ? 0 : Math.sqrt(sum / samples);
    }

    private static double maximumOpeningGap(List<DailyBar> bars, int count) {
        double result = 0;
        for (int i = Math.max(1, bars.size() - count); i < bars.size(); i++) {
            result = Math.max(result, Math.abs(bars.get(i).open().doubleValue() / bars.get(i - 1).close().doubleValue() - 1));
        }
        return result;
    }

    private static void turnoverFactors(List<DailyBar> bars, LinkedHashMap<String, Double> factors,
                                        double roc3, double atrRatio) {
        var cap = bars.getLast().circulatingMarketCap();
        if (cap != null && cap.signum() > 0) {
            factors.put("capitalParticipation", bars.getLast().amount().doubleValue() / cap.doubleValue());
            factors.put("smallCapVolatilityRisk", Math.log10(cap.doubleValue()) - atrRatio * 10);
        }
        var recent = bars.subList(Math.max(0, bars.size() - 20), bars.size());
        var values = recent.stream().map(DailyBar::turnoverRate).filter(java.util.Objects::nonNull)
                .mapToDouble(java.math.BigDecimal::doubleValue).sorted().toArray();
        if (values.length < 10 || bars.getLast().turnoverRate() == null) return;
        var median = values[values.length / 2];
        var pulse = bars.getLast().turnoverRate().doubleValue() / median;
        var persistence = averageTurnover(bars, 5) / averageTurnover(bars, 20);
        var acceleration = averageTurnover(bars, 3) / averageTurnover(bars, 10);
        factors.put("turnoverPulse", -Math.abs(pulse - 1.7));
        factors.put("turnoverPersistence", -Math.abs(persistence - 1.4));
        factors.put("turnoverAcceleration", -Math.abs(acceleration - 1.3));
        factors.put("turnoverPriceQuality", roc3 - Math.max(0, pulse - 2.5) * .02);
    }

    private static double averageTurnover(List<DailyBar> bars, int count) {
        return bars.subList(Math.max(0, bars.size() - count), bars.size()).stream().map(DailyBar::turnoverRate)
                .filter(java.util.Objects::nonNull).mapToDouble(java.math.BigDecimal::doubleValue).average().orElse(0);
    }

    public BarSeries series(List<DailyBar> bars) {
        if (bars.stream().map(DailyBar::priceMode).distinct().count() > 1) {
            throw new IllegalArgumentException("mixed price modes are not allowed");
        }
        var series = new BaseBarSeriesBuilder().withName("daily").build();
        bars.stream().sorted(java.util.Comparator.comparing(DailyBar::tradeDate)).forEach(bar -> series.addBar(series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(bar.tradeDate().atTime(LocalTime.of(15, 0)).atZone(SHANGHAI).toInstant())
                .openPrice(bar.open()).highPrice(bar.high()).lowPrice(bar.low()).closePrice(bar.close())
                .volume(bar.volume()).amount(bar.amount()).build()));
        return series;
    }
}

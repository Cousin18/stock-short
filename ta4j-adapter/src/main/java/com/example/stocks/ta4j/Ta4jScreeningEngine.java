package com.example.stocks.ta4j;

import com.example.stocks.domain.DailyBar;
import org.ta4j.core.*;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.backtest.SlippageExecutionModel;
import org.ta4j.core.analysis.cost.LinearTransactionCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.ROCIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.rules.BooleanRule;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.CrossedDownIndicatorRule;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;

public final class Ta4jScreeningEngine {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    public ScreeningSignal analyze(List<DailyBar> bars) {
        if (bars.size() < 60) return new ScreeningSignal(false, java.util.Map.of(), "历史数据不足60根");
        var series = series(bars);
        var close = new ClosePriceIndicator(series);
        var volume = new VolumeIndicator(series);
        var sma5 = new SMAIndicator(close, 5);
        var sma20 = new SMAIndicator(close, 20);
        var sma60 = new SMAIndicator(close, 60);
        var volume20 = new SMAIndicator(volume, 20);
        var roc20 = new ROCIndicator(close, 20);
        var rsi14 = new RSIIndicator(close, 14);
        var atr14 = new ATRIndicator(series, 14);
        var macdHistogram = new MACDIndicator(close, 12, 26).getHistogram(9);
        var high60 = new HighestValueIndicator(close, 60);
        var end = series.getEndIndex();
        var trend = sma20.getValue(end).minus(sma60.getValue(end)).dividedBy(sma60.getValue(end)).doubleValue();
        var momentum = roc20.getValue(end).doubleValue();
        var volumeRatio = volume.getValue(end).dividedBy(volume20.getValue(end)).doubleValue();
        var dailyChange = close.getValue(end).dividedBy(close.getValue(end - 1)).doubleValue() - 1;
        var openingGap = series.getBar(end).getOpenPrice().dividedBy(close.getValue(end - 1)).doubleValue() - 1;
        var factors = new LinkedHashMap<String, Double>();
        factors.put("trend", trend);
        factors.put("momentum", momentum);
        factors.put("macd", macdHistogram.getValue(end).dividedBy(close.getValue(end)).doubleValue());
        factors.put("volume", volumeRatio - 1);
        factors.put("volatility", -atr14.getValue(end).dividedBy(close.getValue(end)).doubleValue());
        factors.put("rsi", -Math.abs(rsi14.getValue(end).doubleValue() - 60));
        factors.put("breakout", close.getValue(end).dividedBy(high60.getValue(end)).doubleValue() - 1);
        factors.put("liquidity", Math.log10(bars.stream().skip(Math.max(0, bars.size() - 20L))
                .mapToDouble(bar -> bar.amount().doubleValue()).average().orElse(1)));
        factors.put("drawdown", -maximumCloseDrawdown(bars));
        factors.put("limitRisk", -Math.abs(openingGap) - Math.max(0, dailyChange - .07) * 2);
        var candidate = close.getValue(end).isGreaterThan(sma20.getValue(end)) && trend > 0 && momentum > 0
                && volumeRatio > 1 && dailyChange < .095;
        return new ScreeningSignal(candidate, factors, candidate ? "中期趋势向上、动量为正且成交量高于20日均量" : "趋势、动量或量价条件未满足");
    }

    public BacktestResult backtestAlwaysEnterAndExit(List<DailyBar> bars) {
        var series = series(bars);
        var strategy = new BaseStrategy("T+1 verification", BooleanRule.TRUE, BooleanRule.TRUE);
        return runBacktest(series, strategy);
    }

    public BacktestResult backtestTrendStrategy(List<DailyBar> bars) {
        if (bars.size() < 60) throw new IllegalArgumentException("at least sixty bars are required");
        var series = series(bars);
        var close = new ClosePriceIndicator(series);
        var sma5 = new SMAIndicator(close, 5);
        var sma20 = new SMAIndicator(close, 20);
        var sma60 = new SMAIndicator(close, 60);
        var volume = new VolumeIndicator(series);
        var volume20 = new SMAIndicator(volume, 20);
        var roc5 = new ROCIndicator(close, 5);
        var entry = new OverIndicatorRule(close, sma20).and(new OverIndicatorRule(sma20, sma60))
                .and(new OverIndicatorRule(roc5, 0)).and(new OverIndicatorRule(volume, volume20));
        var strategy = new BaseStrategy("multifactor-v2", entry,
                new CrossedDownIndicatorRule(sma5, sma20), 20);
        return runBacktest(series, strategy);
    }

    private BacktestResult runBacktest(BarSeries series, Strategy strategy) {
        var slippage = new SlippageExecutionModel(series.numFactory().numOf(.001));
        var manager = new BarSeriesManager(series, new LinearTransactionCostModel(.0013), new ZeroCostModel(), slippage);
        var record = manager.run(strategy);
        if (record.getPositions().isEmpty()) return new BacktestResult(-1, -1, 0, 0, 0, 0, 0, 0);
        var position = record.getPositions().getFirst();
        var entry = position.getEntry().getIndex();
        var exit = position.getExit() == null ? -1 : position.getExit().getIndex();
        var grossReturn = position.getGrossReturn().doubleValue();
        var closed = record.getPositions().stream().filter(Position::isClosed).toList();
        var winRate = closed.isEmpty() ? 0 : closed.stream().filter(Position::hasProfit).count() / (double) closed.size();
        var averageHolding = closed.stream().mapToInt(p -> p.getExit().getIndex() - p.getEntry().getIndex()).average().orElse(0);
        var totalReturn = closed.stream().mapToDouble(p -> p.getGrossReturn().doubleValue()).reduce(1, (a, b) -> a * b) - 1;
        return new BacktestResult(entry, exit, record.getPositionCount(), totalReturn == 0 ? grossReturn - 1 : totalReturn,
                maximumDrawdown(closed), winRate, averageHolding, 0);
    }

    private static double maximumDrawdown(List<Position> positions) {
        double equity = 1, peak = 1, drawdown = 0;
        for (var position : positions) {
            equity *= position.getGrossReturn().doubleValue();
            peak = Math.max(peak, equity);
            drawdown = Math.max(drawdown, (peak - equity) / peak);
        }
        return drawdown;
    }

    private static double maximumCloseDrawdown(List<DailyBar> bars) {
        double peak = 0, drawdown = 0;
        for (var bar : bars.subList(Math.max(0, bars.size() - 60), bars.size())) {
            var close = bar.close().doubleValue();
            peak = Math.max(peak, close);
            drawdown = Math.max(drawdown, (peak - close) / peak);
        }
        return drawdown;
    }

    public BarSeries series(List<DailyBar> bars) {
        var series = new BaseBarSeriesBuilder().withName("daily").build();
        bars.stream().sorted(java.util.Comparator.comparing(DailyBar::tradeDate)).forEach(bar -> series.addBar(series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(bar.tradeDate().atTime(LocalTime.of(15, 0)).atZone(SHANGHAI).toInstant())
                .openPrice(bar.open()).highPrice(bar.high()).lowPrice(bar.low()).closePrice(bar.close())
                .volume(bar.volume()).amount(bar.amount()).build()));
        return series;
    }
}

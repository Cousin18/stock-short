package com.example.stocks.ta4j;

import com.example.stocks.domain.DailyBar;
import org.ta4j.core.*;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.backtest.SlippageExecutionModel;
import org.ta4j.core.analysis.cost.LinearTransactionCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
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
        if (bars.size() < 20) return new ScreeningSignal(false, java.util.Map.of(), "历史数据不足20根");
        var series = series(bars);
        var close = new ClosePriceIndicator(series);
        var volume = new VolumeIndicator(series);
        var sma5 = new SMAIndicator(close, 5);
        var sma20 = new SMAIndicator(close, 20);
        var volume20 = new SMAIndicator(volume, 20);
        var end = series.getEndIndex();
        var trend = close.getValue(end).minus(sma20.getValue(end)).dividedBy(sma20.getValue(end)).doubleValue();
        var momentum = sma5.getValue(end).minus(sma20.getValue(end)).dividedBy(sma20.getValue(end)).doubleValue();
        var volumeRatio = volume.getValue(end).dividedBy(volume20.getValue(end)).doubleValue();
        var factors = new LinkedHashMap<String, Double>();
        factors.put("trend", trend);
        factors.put("momentum", momentum);
        factors.put("volume", volumeRatio - 1);
        var candidate = trend > 0 && momentum > 0 && volumeRatio > 1;
        return new ScreeningSignal(candidate, factors, candidate ? "收盘价与短均线位于20日均线上方，成交量高于20日均量" : "趋势或量价条件未满足");
    }

    public BacktestResult backtestAlwaysEnterAndExit(List<DailyBar> bars) {
        var series = series(bars);
        var strategy = new BaseStrategy("T+1 verification", BooleanRule.TRUE, BooleanRule.TRUE);
        return runBacktest(series, strategy);
    }

    public BacktestResult backtestTrendStrategy(List<DailyBar> bars) {
        if (bars.size() < 20) throw new IllegalArgumentException("at least twenty bars are required");
        var series = series(bars);
        var close = new ClosePriceIndicator(series);
        var sma5 = new SMAIndicator(close, 5);
        var sma20 = new SMAIndicator(close, 20);
        var strategy = new BaseStrategy("trend-volume-v1", new OverIndicatorRule(sma5, sma20),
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

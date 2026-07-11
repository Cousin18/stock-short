package com.example.stocks.analysis;

import com.example.stocks.data.DefaultMarketDataValidator;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.ScreeningResult;
import com.example.stocks.domain.Security;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.PriceMode;
import com.example.stocks.ta4j.ScreeningSignal;
import com.example.stocks.ta4j.Ta4jScreeningEngine;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AfterCloseAnalysisService {
    private static final System.Logger LOG = System.getLogger(AfterCloseAnalysisService.class.getName());
    private static final Map<String, Double> FACTOR_WEIGHTS = factorWeights();
    private final MarketDataRepository repository;
    private final AnalysisConfig config;
    private final DefaultMarketDataValidator validator = new DefaultMarketDataValidator();
    private final Ta4jScreeningEngine engine = new Ta4jScreeningEngine();

    public AfterCloseAnalysisService(MarketDataRepository repository, AnalysisConfig config) {
        this.repository = repository;
        this.config = config;
    }

    public AnalysisConfig config() {
        return config;
    }

    public Flux<ScreeningResult> run(long runId, LocalDate tradeDate, String datasetVersion) {
        return run(runId, tradeDate, datasetVersion, null);
    }

    public Flux<ScreeningResult> run(long runId, LocalDate tradeDate, String datasetVersion, BigDecimal maximumPrice) {
        return repository.findTradingDaysEndingAt(Market.SSE, tradeDate, config.historyBars()).collectList()
                .filter(days -> !days.isEmpty() && days.getLast().equals(tradeDate))
                .switchIfEmpty(Mono.error(new IllegalStateException("trading calendar is incomplete: " + tradeDate)))
                .flatMapMany(days -> repository.findTargetSecurities(tradeDate).filter(s -> eligible(s, tradeDate))
                        .flatMap(s -> analyze(s, days.getFirst(), tradeDate, datasetVersion, maximumPrice),
                                config.parallelism()))
                .collectList().map(this::score).flatMapMany(Flux::fromIterable)
                .sort(Comparator.comparingDouble(Candidate::score).reversed()
                        .thenComparingLong(candidate -> candidate.security().id()))
                .take(config.topN()).collectList()
                .flatMapMany(candidates -> {
                    var results = rank(runId, candidates);
                    return repository.replaceResults(runId, results).thenMany(Flux.fromIterable(results));
                });
    }

    private Mono<Candidate> analyze(Security security, LocalDate historyStart, LocalDate tradeDate,
                                    String datasetVersion, BigDecimal maximumPrice) {
        return repository.findDailyBars(security.id(), historyStart, tradeDate, datasetVersion,
                        PriceMode.FORWARD_ADJUSTED)
                .takeLast(config.historyBars()).collectList().filter(bars -> bars.size() >= 30)
                .filter(bars -> bars.getLast().tradeDate().equals(tradeDate))
                .filter(bars -> maximumPrice == null || bars.getLast().close().compareTo(maximumPrice) < 0)
                .filter(bars -> bars.stream().mapToDouble(b -> b.amount().doubleValue()).average().orElse(0) >= config.minimumAverageAmount())
                .map(bars -> new Candidate(security, 0, engine.analyze(bars), bars.getLast().close()))
                .filter(candidate -> candidate.signal().candidate())
                .onErrorResume(error -> {
                    LOG.log(System.Logger.Level.WARNING,
                            "证券分析失败 securityId={0}, tradeDate={1}, dataset={2}: {3}",
                            security.id(), tradeDate, datasetVersion, error.toString());
                    return Mono.empty();
                });
    }

    private boolean eligible(Security security, LocalDate tradeDate) {
        return validator.isTarget(security) && security.listed() && !security.riskWarning()
                && ChronoUnit.DAYS.between(security.listedOn(), tradeDate) >= 120;
    }

    private List<Candidate> score(List<Candidate> candidates) {
        return candidates.stream().map(candidate -> {
            var factors = new LinkedHashMap<>(candidate.signal().factors());
            factors.put("closePrice", candidate.close().doubleValue());
            var signal = new ScreeningSignal(true, factors, explain(candidates, candidate, FACTOR_WEIGHTS));
            var available = FACTOR_WEIGHTS.entrySet().stream()
                    .filter(weight -> factors.containsKey(weight.getKey())).toList();
            var totalWeight = available.stream().mapToDouble(Map.Entry::getValue).sum();
            var score = available.stream().mapToDouble(weight -> weight.getValue()
                    * percentile(candidates, candidate, weight.getKey())).sum() / totalWeight;
            return new Candidate(candidate.security(), score, signal, candidate.close());
        }).toList();
    }

    private static Map<String, Double> factorWeights() {
        var weights = new LinkedHashMap<String, Double>();
        weights.put("trend", 12d); weights.put("momentum", 10d); weights.put("macd", 8d); weights.put("volume", 6d);
        weights.put("volatility", 5d); weights.put("rsi", 5d); weights.put("breakout", 5d); weights.put("liquidity", 3d);
        weights.put("drawdown", 5d); weights.put("limitRisk", 5d); weights.put("ma20BiasRisk", 8d);
        weights.put("upStreakRisk", 5d); weights.put("pullbackRisk", 5d); weights.put("stagnationRisk", 6d);
        weights.put("macdDecayRisk", 7d); weights.put("tailRisk", 8d); weights.put("turnoverPulse", 7d);
        weights.put("turnoverPersistence", 5d); weights.put("turnoverAcceleration", 5d);
        weights.put("turnoverPriceQuality", 7d); weights.put("capitalParticipation", 4d);
        weights.put("smallCapVolatilityRisk", 6d);
        return java.util.Collections.unmodifiableMap(weights);
    }

    private static String explain(List<Candidate> candidates, Candidate candidate, Map<String, Double> weights) {
        var strengths = weights.entrySet().stream().filter(entry -> candidate.signal().factors().containsKey(entry.getKey()))
                .sorted(Comparator.<Map.Entry<String, Double>>comparingDouble(entry ->
                        entry.getValue() * percentile(candidates, candidate, entry.getKey())).reversed())
                .limit(3).map(entry -> label(entry.getKey()) + "前"
                        + Math.max(1, Math.round(100 - percentile(candidates, candidate, entry.getKey()))) + "%")
                .toList();
        var risks = weights.entrySet().stream().filter(entry -> candidate.signal().factors().containsKey(entry.getKey()))
                .filter(entry -> percentile(candidates, candidate, entry.getKey()) < 40)
                .sorted(Comparator.<Map.Entry<String, Double>>comparingDouble(entry ->
                        entry.getValue() * (100 - percentile(candidates, candidate, entry.getKey()))).reversed())
                .limit(2).map(entry -> riskLabel(entry.getKey()) + "（后"
                        + Math.max(1, Math.round(percentile(candidates, candidate, entry.getKey()))) + "%）")
                .toList();
        var result = "亮点：" + String.join("；", strengths);
        if (!risks.isEmpty()) result += "；风险：" + String.join("；", risks);
        return result;
    }

    private static String label(String factor) {
        return switch (factor) {
            case "trend" -> "趋势强度"; case "momentum" -> "动量"; case "macd" -> "MACD"; case "volume" -> "量能";
            case "volatility" -> "低波动"; case "rsi" -> "RSI状态"; case "breakout" -> "价格位置";
            case "liquidity" -> "流动性"; case "drawdown" -> "回撤控制"; case "limitRisk" -> "涨停与跳空风险";
            case "ma20BiasRisk" -> "MA20成本距离"; case "upStreakRisk" -> "连涨风险"; case "pullbackRisk" -> "回调充分度";
            case "stagnationRisk" -> "放量滞涨"; case "macdDecayRisk" -> "MACD柱变化"; case "tailRisk" -> "尾部风险";
            case "turnoverPulse" -> "换手脉冲"; case "turnoverPersistence" -> "换手持续性";
            case "turnoverAcceleration" -> "换手加速度"; case "turnoverPriceQuality" -> "换手量价质量";
            case "capitalParticipation" -> "资金参与强度"; case "smallCapVolatilityRisk" -> "市值波动匹配"; default -> factor;
        };
    }

    private static String riskLabel(String factor) {
        return switch (factor) {
            case "trend" -> "趋势偏弱"; case "momentum" -> "动量不足"; case "macd" -> "MACD偏弱"; case "volume" -> "量能不足";
            case "volatility" -> "波动偏大"; case "rsi" -> "RSI偏离"; case "breakout" -> "位置偏低";
            case "liquidity" -> "流动性一般"; case "drawdown" -> "回撤偏大"; case "limitRisk" -> "追高风险";
            case "ma20BiasRisk" -> "远离MA20"; case "upStreakRisk" -> "连续上涨过久"; case "pullbackRisk" -> "回调不充分";
            case "stagnationRisk" -> "放量滞涨"; case "macdDecayRisk" -> "MACD动能衰减"; case "tailRisk" -> "尾部风险偏高";
            case "turnoverPulse" -> "换手异常"; case "turnoverPersistence" -> "换手持续性不足";
            case "turnoverAcceleration" -> "换手快速退潮"; case "turnoverPriceQuality" -> "换手量价背离";
            case "capitalParticipation" -> "资金参与不足"; case "smallCapVolatilityRisk" -> "小市值高波动"; default -> factor;
        };
    }

    private static double percentile(List<Candidate> candidates, Candidate candidate, String factor) {
        var value = candidate.signal().factors().get(factor);
        if (value == null || !Double.isFinite(value)) return 50;
        var available = candidates.stream().map(c -> c.signal().factors().get(factor))
                .filter(java.util.Objects::nonNull).filter(Double::isFinite).toList();
        if (available.size() <= 1) return 50;
        var less = available.stream().filter(v -> v < value).count();
        var equal = available.stream().filter(v -> Double.compare(v, value) == 0).count();
        return 100d * (less + (equal - 1) / 2d) / (available.size() - 1);
    }

    private static List<ScreeningResult> rank(long runId, List<Candidate> candidates) {
        var rank = new int[]{0};
        return candidates.stream().map(c -> new ScreeningResult(runId, c.security().id(), c.security().symbol(),
                c.security().name(), c.score(), ++rank[0], c.signal().factors(), c.signal().reasons())).toList();
    }

    private record Candidate(Security security, double score, ScreeningSignal signal, BigDecimal close) {}
}

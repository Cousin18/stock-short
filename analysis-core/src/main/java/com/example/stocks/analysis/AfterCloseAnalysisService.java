package com.example.stocks.analysis;

import com.example.stocks.data.DefaultMarketDataValidator;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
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
    private final MarketDataRepository repository;
    private final AnalysisConfig config;
    private final DefaultMarketDataValidator validator = new DefaultMarketDataValidator();
    private final Ta4jScreeningEngine engine = new Ta4jScreeningEngine();

    public AfterCloseAnalysisService(MarketDataRepository repository, AnalysisConfig config) {
        this.repository = repository;
        this.config = config;
    }

    public Flux<ScreeningResult> run(long runId, LocalDate tradeDate, String datasetVersion) {
        return run(runId, tradeDate, datasetVersion, null);
    }

    public Flux<ScreeningResult> run(long runId, LocalDate tradeDate, String datasetVersion, BigDecimal maximumPrice) {
        return repository.findTargetSecurities().filter(s -> eligible(s, tradeDate))
                .flatMap(s -> analyze(s, tradeDate, datasetVersion, maximumPrice), config.parallelism()).collectList()
                .map(this::score).flatMapMany(Flux::fromIterable)
                .sort(Comparator.comparingDouble(Candidate::score).reversed()).take(config.topN()).collectList()
                .flatMapMany(candidates -> {
                    var results = rank(runId, candidates);
                    return repository.saveResults(Flux.fromIterable(results)).thenMany(Flux.fromIterable(results));
                });
    }

    private Mono<Candidate> analyze(Security security, LocalDate tradeDate, String datasetVersion, BigDecimal maximumPrice) {
        return repository.findDailyBars(security.id(), tradeDate.minusDays(config.historyBars() * 2L), tradeDate, datasetVersion)
                .takeLast(config.historyBars()).collectList().filter(bars -> bars.size() >= 60)
                .filter(bars -> maximumPrice == null || bars.getLast().close().compareTo(maximumPrice) < 0)
                .filter(bars -> bars.stream().mapToDouble(b -> b.amount().doubleValue()).average().orElse(0) >= config.minimumAverageAmount())
                .map(bars -> new Candidate(security, 0, engine.analyze(bars), bars.getLast().close()))
                .filter(candidate -> candidate.signal().candidate())
                .onErrorResume(error -> Mono.empty());
    }

    private boolean eligible(Security security, LocalDate tradeDate) {
        return validator.isTarget(security) && security.listed() && !security.riskWarning()
                && ChronoUnit.DAYS.between(security.listedOn(), tradeDate) >= 120;
    }

    private List<Candidate> score(List<Candidate> candidates) {
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("trend", .15); weights.put("momentum", .12); weights.put("macd", .12); weights.put("volume", .08);
        weights.put("volatility", .08); weights.put("rsi", .08); weights.put("breakout", .08); weights.put("liquidity", .08);
        weights.put("drawdown", .12); weights.put("limitRisk", .09);
        return candidates.stream().map(candidate -> {
            var factors = new LinkedHashMap<>(candidate.signal().factors());
            factors.put("closePrice", candidate.close().doubleValue());
            var signal = new ScreeningSignal(true, factors, explain(candidates, candidate, weights));
            var score = weights.entrySet().stream().mapToDouble(weight -> weight.getValue()
                    * percentile(candidates, candidate, weight.getKey())).sum();
            return new Candidate(candidate.security(), score, signal, candidate.close());
        }).toList();
    }

    private static String explain(List<Candidate> candidates, Candidate candidate, Map<String, Double> weights) {
        return weights.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Double>>comparingDouble(entry ->
                        entry.getValue() * percentile(candidates, candidate, entry.getKey())).reversed())
                .limit(3).map(entry -> label(entry.getKey()) + "位于候选池前"
                        + Math.max(1, Math.round(100 - percentile(candidates, candidate, entry.getKey()))) + "%")
                .collect(java.util.stream.Collectors.joining("；"));
    }

    private static String label(String factor) {
        return switch (factor) {
            case "trend" -> "趋势强度"; case "momentum" -> "动量"; case "macd" -> "MACD"; case "volume" -> "量能";
            case "volatility" -> "低波动"; case "rsi" -> "RSI状态"; case "breakout" -> "价格位置";
            case "liquidity" -> "流动性"; case "drawdown" -> "回撤控制"; case "limitRisk" -> "涨停与跳空风险"; default -> factor;
        };
    }

    private static double percentile(List<Candidate> candidates, Candidate candidate, String factor) {
        if (candidates.size() == 1) return 50;
        var value = candidate.signal().factors().getOrDefault(factor, 0d);
        var less = candidates.stream().filter(c -> c.signal().factors().getOrDefault(factor, 0d) < value).count();
        var equal = candidates.stream().filter(c -> Double.compare(c.signal().factors().getOrDefault(factor, 0d), value) == 0).count();
        return 100d * (less + (equal - 1) / 2d) / (candidates.size() - 1);
    }

    private static List<ScreeningResult> rank(long runId, List<Candidate> candidates) {
        var rank = new int[]{0};
        return candidates.stream().map(c -> new ScreeningResult(runId, c.security().id(), c.security().symbol(),
                c.security().name(), c.score(), ++rank[0], c.signal().factors(), c.signal().reasons())).toList();
    }

    private record Candidate(Security security, double score, ScreeningSignal signal, BigDecimal close) {}
}

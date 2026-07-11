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
                .map(engine::analyze).filter(ScreeningSignal::candidate)
                .map(signal -> new Candidate(security, 0, signal))
                .onErrorResume(error -> Mono.empty());
    }

    private boolean eligible(Security security, LocalDate tradeDate) {
        return validator.isTarget(security) && security.listed() && !security.riskWarning()
                && ChronoUnit.DAYS.between(security.listedOn(), tradeDate) >= 120;
    }

    private List<Candidate> score(List<Candidate> candidates) {
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("trend", .25); weights.put("momentum", .20); weights.put("volume", .15);
        weights.put("volatility", .15); weights.put("rsi", .10); weights.put("breakout", .15);
        return candidates.stream().map(candidate -> new Candidate(candidate.security(), weights.entrySet().stream()
                .mapToDouble(weight -> weight.getValue() * percentile(candidates, candidate, weight.getKey())).sum(), candidate.signal())).toList();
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

    private record Candidate(Security security, double score, ScreeningSignal signal) {}
}

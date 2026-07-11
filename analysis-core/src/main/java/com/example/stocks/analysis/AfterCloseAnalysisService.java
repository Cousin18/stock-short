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
import java.util.Comparator;
import java.util.List;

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
        return repository.findTargetSecurities().filter(s -> eligible(s, tradeDate))
                .flatMap(s -> analyze(s, tradeDate, datasetVersion), config.parallelism())
                .sort(Comparator.comparingDouble(Candidate::score).reversed()).take(config.topN()).collectList()
                .flatMapMany(candidates -> {
                    var results = rank(runId, candidates);
                    return repository.saveResults(Flux.fromIterable(results)).thenMany(Flux.fromIterable(results));
                });
    }

    private Mono<Candidate> analyze(Security security, LocalDate tradeDate, String datasetVersion) {
        return repository.findDailyBars(security.id(), tradeDate.minusDays(config.historyBars() * 2L), tradeDate, datasetVersion)
                .takeLast(config.historyBars()).collectList().filter(bars -> bars.size() >= 20)
                .filter(bars -> bars.stream().mapToDouble(b -> b.amount().doubleValue()).average().orElse(0) >= config.minimumAverageAmount())
                .map(engine::analyze).filter(ScreeningSignal::candidate)
                .map(signal -> new Candidate(security, score(signal), signal))
                .onErrorResume(error -> Mono.empty());
    }

    private boolean eligible(Security security, LocalDate tradeDate) {
        return validator.isTarget(security) && security.listed() && !security.riskWarning()
                && ChronoUnit.DAYS.between(security.listedOn(), tradeDate) >= 120;
    }

    private static double score(ScreeningSignal signal) {
        var f = signal.factors();
        return Math.max(0, Math.min(100, 50 + f.getOrDefault("trend", 0d) * 500
                + f.getOrDefault("momentum", 0d) * 300 + f.getOrDefault("volume", 0d) * 20));
    }

    private static List<ScreeningResult> rank(long runId, List<Candidate> candidates) {
        var rank = new int[]{0};
        return candidates.stream().map(c -> new ScreeningResult(runId, c.security().id(), c.security().symbol(),
                c.security().name(), c.score(), ++rank[0], c.signal().factors(), c.signal().reasons())).toList();
    }

    private record Candidate(Security security, double score, ScreeningSignal signal) {}
}

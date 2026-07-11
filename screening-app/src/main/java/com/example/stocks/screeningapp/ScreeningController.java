package com.example.stocks.screeningapp;

import com.example.stocks.analysis.AfterCloseAnalysisService;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.ScreeningResult;
import com.example.stocks.domain.AnalysisRunStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.Map;

@RestController
public final class ScreeningController {
    private final MarketDataRepository repository;
    private final AfterCloseAnalysisService analysis;
    private final StrategyConfigCodec configCodec = new StrategyConfigCodec();

    public ScreeningController(MarketDataRepository repository, AfterCloseAnalysisService analysis) {
        this.repository = repository;
        this.analysis = analysis;
    }

    @GetMapping("/api/datasets/latest")
    Mono<Map<String, LocalDate>> latestDataset() {
        return repository.findLatestPublishedTradeDate().map(date -> Map.of("tradeDate", date));
    }

    @PostMapping("/api/analysis-runs")
    Flux<ScreeningResult> run(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tradeDate,
                              @RequestParam(required = false) BigDecimal maxPrice) {
        if (maxPrice != null && maxPrice.signum() <= 0) return Flux.error(new IllegalArgumentException("maxPrice must be positive"));
        return repository.findPublishedBatch(tradeDate)
                .switchIfEmpty(reactor.core.publisher.Mono.error(new IllegalStateException("published dataset not found")))
                .flatMap(batch -> repository.hasSufficientHistory(tradeDate, 30, .98)
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(reactor.core.publisher.Mono.error(new IllegalStateException("insufficient market history")))
                        .thenReturn(batch))
                .flatMapMany(batch -> {
                    var configSnapshot = configCodec.snapshot(analysis.config(), maxPrice);
                    return repository.createAnalysisRun(tradeDate, batch.version(), "short-term-v1",
                                    configCodec.hash(configSnapshot), configSnapshot)
                            .flatMapMany(run -> analysis.run(run.id(), tradeDate, batch.version(), maxPrice)
                                    .collectList()
                                    .flatMapMany(results -> repository.updateAnalysisRunStatus(
                                                    run.id(), AnalysisRunStatus.COMPLETED, null)
                                            .thenMany(Flux.fromIterable(results)))
                                    .onErrorResume(error -> repository.updateAnalysisRunStatus(
                                                    run.id(), AnalysisRunStatus.FAILED, error.getMessage())
                                            .thenMany(Flux.error(error))));
                });
    }

    Flux<ScreeningResult> run(long runId, LocalDate tradeDate) {
        return run(tradeDate, null);
    }

    @GetMapping("/api/observation-pools/{runId}")
    Flux<ScreeningResult> results(@PathVariable long runId) {
        return repository.findResults(runId);
    }
}

package com.example.stocks.screeningapp;

import com.example.stocks.analysis.AfterCloseAnalysisService;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.ScreeningResult;
import com.example.stocks.domain.AnalysisRun;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.Map;

@RestController
public final class ScreeningController {
    private final MarketDataRepository repository;
    private final AfterCloseAnalysisService analysis;

    public ScreeningController(MarketDataRepository repository, AfterCloseAnalysisService analysis) {
        this.repository = repository;
        this.analysis = analysis;
    }

    @GetMapping("/api/datasets/latest")
    Mono<Map<String, LocalDate>> latestDataset() {
        return repository.findLatestPublishedTradeDate().map(date -> Map.of("tradeDate", date));
    }

    @PostMapping("/api/analysis-runs")
    Flux<ScreeningResult> run(@RequestParam long runId,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tradeDate,
                              @RequestParam(required = false) BigDecimal maxPrice) {
        if (maxPrice != null && maxPrice.signum() <= 0) return Flux.error(new IllegalArgumentException("maxPrice must be positive"));
        return repository.findPublishedBatch(tradeDate)
                .switchIfEmpty(reactor.core.publisher.Mono.error(new IllegalStateException("published dataset not found")))
                .flatMap(batch -> repository.hasSufficientHistory(tradeDate, 60, .98)
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(reactor.core.publisher.Mono.error(new IllegalStateException("insufficient market history")))
                        .thenReturn(batch))
                .flatMapMany(batch -> {
                    var run = new AnalysisRun(runId, tradeDate, batch.version(), "multifactor-v2",
                            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "RUNNING", Instant.now());
                    return repository.saveAnalysisRun(run).thenMany(analysis.run(runId, tradeDate, batch.version(), maxPrice))
                            .collectList().flatMapMany(results -> repository.updateAnalysisRunStatus(runId, "SUCCEEDED")
                                    .thenMany(Flux.fromIterable(results)));
                });
    }

    Flux<ScreeningResult> run(long runId, LocalDate tradeDate) {
        return run(runId, tradeDate, null);
    }

    @GetMapping("/api/observation-pools/{runId}")
    Flux<ScreeningResult> results(@PathVariable long runId) {
        return repository.findResults(runId);
    }
}

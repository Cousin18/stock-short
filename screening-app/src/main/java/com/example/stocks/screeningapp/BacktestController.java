package com.example.stocks.screeningapp;

import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.ta4j.BacktestResult;
import com.example.stocks.ta4j.Ta4jScreeningEngine;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

@RestController
public final class BacktestController {
    private final MarketDataRepository repository;
    private final Ta4jScreeningEngine engine = new Ta4jScreeningEngine();

    public BacktestController(MarketDataRepository repository) { this.repository = repository; }

    @PostMapping("/api/backtests")
    Mono<BacktestResult> backtest(@RequestParam long securityId,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tradeDate,
                                  @RequestParam(defaultValue = "trend-volume") String mode) {
        return repository.findPublishedBatch(tradeDate)
                .switchIfEmpty(Mono.error(new IllegalStateException("published dataset not found")))
                .flatMap(batch -> repository.findDailyBars(securityId, tradeDate.minusYears(2), tradeDate, batch.version()).collectList())
                .filter(bars -> bars.size() >= (mode.equals("execution-check") ? 3 : 60))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("insufficient history")))
                .map(bars -> mode.equals("execution-check") ? engine.backtestAlwaysEnterAndExit(bars) : engine.backtestTrendStrategy(bars));
    }
}

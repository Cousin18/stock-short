package com.example.stocks.data;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.DatasetBatch;
import com.example.stocks.domain.AnalysisRun;
import com.example.stocks.domain.ScreeningResult;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

public interface MarketDataRepository extends MarketDataSink {
    Flux<Security> findTargetSecurities();
    Flux<DailyBar> findDailyBars(long securityId, LocalDate from, LocalDate to, String datasetVersion);
    Mono<DatasetBatch> findPublishedBatch(LocalDate tradeDate);
    default Mono<LocalDate> findLatestPublishedTradeDate() { return Mono.empty(); }
    default Mono<Boolean> hasSufficientHistory(LocalDate tradeDate, int minimumBars, double minimumCoverage) {
        return Mono.just(true);
    }
    Mono<Void> saveResults(Flux<ScreeningResult> results);
    Flux<ScreeningResult> findResults(long runId);
    default Mono<AnalysisRun> saveAnalysisRun(AnalysisRun run) { return Mono.just(run); }
    default Mono<Void> updateAnalysisRunStatus(long runId, String status) { return Mono.empty(); }
}

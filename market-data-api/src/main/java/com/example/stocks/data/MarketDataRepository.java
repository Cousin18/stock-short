package com.example.stocks.data;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.DatasetBatch;
import com.example.stocks.domain.AnalysisRun;
import com.example.stocks.domain.ScreeningResult;
import com.example.stocks.domain.Security;
import com.example.stocks.domain.PriceMode;
import com.example.stocks.domain.Market;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;
import com.example.stocks.domain.AnalysisRunStatus;

public interface MarketDataRepository extends MarketDataSink {
    Flux<Security> findTargetSecurities();
    default Flux<Security> findTargetSecurities(LocalDate tradeDate) {
        return findTargetSecurities();
    }
    Flux<DailyBar> findDailyBars(long securityId, LocalDate from, LocalDate to, String datasetVersion);
    default Flux<DailyBar> findDailyBars(long securityId, LocalDate from, LocalDate to,
                                         String datasetVersion, PriceMode priceMode) {
        return findDailyBars(securityId, from, to, datasetVersion).map(bar -> bar.withPriceMode(priceMode));
    }
    default Flux<LocalDate> findTradingDays(Market market, LocalDate from, LocalDate to) {
        return Flux.fromStream(from.datesUntil(to.plusDays(1)));
    }
    default Flux<LocalDate> findTradingDaysEndingAt(Market market, LocalDate tradeDate, int count) {
        return Flux.range(0, count).map(index -> tradeDate.minusDays(count - 1L - index));
    }
    default Mono<Boolean> isTradingDay(Market market, LocalDate tradeDate) {
        return findTradingDays(market, tradeDate, tradeDate).hasElements();
    }
    Mono<DatasetBatch> findPublishedBatch(LocalDate tradeDate);
    default Mono<LocalDate> findLatestPublishedTradeDate() { return Mono.empty(); }
    default Mono<Boolean> hasSufficientHistory(LocalDate tradeDate, int minimumBars, double minimumCoverage) {
        return Mono.just(true);
    }
    Mono<Void> saveResults(Flux<ScreeningResult> results);
    default Mono<Void> replaceResults(long runId, List<ScreeningResult> results) {
        return saveResults(Flux.fromIterable(results));
    }
    Flux<ScreeningResult> findResults(long runId);
    default Mono<AnalysisRun> createAnalysisRun(LocalDate tradeDate, String datasetVersion,
                                                String strategyVersion, String configHash,
                                                String configSnapshot) {
        return Mono.error(new UnsupportedOperationException("analysis run creation is not supported"));
    }
    default Mono<Void> updateAnalysisRunStatus(long runId, AnalysisRunStatus status, String errorMessage) {
        return Mono.empty();
    }
}

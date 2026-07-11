package com.example.stocks.screeningapp;

import com.example.stocks.analysis.AfterCloseAnalysisService;
import com.example.stocks.analysis.AnalysisConfig;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.Instant;
import java.util.Map;
import java.util.ArrayList;
import reactor.test.StepVerifier;

class ScreeningApiTest {
    @Test
    void returnsLatestPublishedTradeDate() {
        WebTestClient.bindToController(new ScreeningController(new Repo(null), null)).build().get()
                .uri("/api/datasets/latest").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.tradeDate").isEqualTo("2026-07-10");
    }

    @Test
    void rejectsNonPositiveMaximumPrice() {
        WebTestClient.bindToController(new ScreeningController(new Repo(null), null))
                .controllerAdvice(new ApiErrorHandler()).build().post()
                .uri("/api/analysis-runs?runId=1&tradeDate=2026-07-10&maxPrice=0").exchange()
                .expectStatus().isBadRequest().expectBody().jsonPath("$.code").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void returnsObservationPoolByRun() {
        var result = new ScreeningResult(9, 1, "600000", "浦发银行", 88.5, 1, Map.of("trend", .1), "趋势向上");
        WebTestClient.bindToController(new ScreeningController(new Repo(result), null)).build().get()
                .uri("/api/observation-pools/9").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$[0].symbol").isEqualTo("600000").jsonPath("$[0].rank").isEqualTo(1);
    }

    @Test
    void rejectsAnalysisWhenHistoryCoverageIsInsufficient() {
        var controller = new ScreeningController(new Repo(null), null);

        StepVerifier.create(controller.run(10, LocalDate.of(2026, 7, 10)))
                .expectErrorMessage("insufficient market history").verify();
    }

    @Test
    void usesDatabaseRunIdAndCompletesLifecycle() {
        var repository = new LifecycleRepo(false);
        var analysis = new AfterCloseAnalysisService(repository, new AnalysisConfig(80, 10, 2, 100_000));
        var controller = new ScreeningController(repository, analysis);

        StepVerifier.create(controller.run(LocalDate.of(2026, 7, 10), null).collectList())
                .expectNext(java.util.List.of()).verifyComplete();

        org.junit.jupiter.api.Assertions.assertEquals(42L, repository.created.id());
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of(AnalysisRunStatus.COMPLETED), repository.statuses);
    }

    @Test
    void marksRunFailedAndPreservesSystemError() {
        var repository = new LifecycleRepo(true);
        var analysis = new AfterCloseAnalysisService(repository, new AnalysisConfig(80, 10, 2, 100_000));
        var controller = new ScreeningController(repository, analysis);

        StepVerifier.create(controller.run(LocalDate.of(2026, 7, 10), null))
                .expectErrorMessage("database unavailable").verify();
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of(AnalysisRunStatus.FAILED), repository.statuses);
    }

    record Repo(ScreeningResult result) implements MarketDataRepository {
        public Flux<ScreeningResult> findResults(long runId) { return Flux.just(result); }
        public Flux<Security> findTargetSecurities() { return Flux.empty(); }
        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to, String version) { return Flux.empty(); }
        public Mono<DatasetBatch> findPublishedBatch(LocalDate date) { return Mono.just(new DatasetBatch(1,"D1",date,BatchStatus.PUBLISHED,100,100, Instant.now())); }
        public Mono<LocalDate> findLatestPublishedTradeDate() { return Mono.just(LocalDate.of(2026, 7, 10)); }
        public Mono<Boolean> hasSufficientHistory(LocalDate date, int minimumBars, double minimumCoverage) { return Mono.just(false); }
        public Mono<Void> saveSecurities(Flux<Security> values) { return values.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> values) { return values.then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
        public Mono<Void> saveResults(Flux<ScreeningResult> values) { return values.then(); }
    }

    static final class LifecycleRepo implements MarketDataRepository {
        private final boolean fail;
        private final java.util.List<AnalysisRunStatus> statuses = new ArrayList<>();
        private AnalysisRun created;

        LifecycleRepo(boolean fail) { this.fail = fail; }

        public Mono<AnalysisRun> createAnalysisRun(LocalDate date, String dataset, String strategy,
                                                   String hash, String snapshot) {
            created = new AnalysisRun(42, date, dataset, strategy, hash, snapshot,
                    AnalysisRunStatus.RUNNING, null, Instant.now(), null);
            return Mono.just(created);
        }

        public Mono<Void> updateAnalysisRunStatus(long id, AnalysisRunStatus status, String error) {
            statuses.add(status);
            return Mono.empty();
        }

        public Flux<Security> findTargetSecurities() {
            return fail ? Flux.error(new IllegalStateException("database unavailable")) : Flux.empty();
        }

        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to, String version) {
            return Flux.empty();
        }

        public Mono<DatasetBatch> findPublishedBatch(LocalDate date) {
            return Mono.just(new DatasetBatch(1, "D1", date, BatchStatus.PUBLISHED, 1, 1, Instant.now()));
        }

        public Mono<Boolean> hasSufficientHistory(LocalDate date, int bars, double coverage) { return Mono.just(true); }
        public Flux<ScreeningResult> findResults(long id) { return Flux.empty(); }
        public Mono<Void> saveSecurities(Flux<Security> values) { return values.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> values) { return values.then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
        public Mono<Void> saveResults(Flux<ScreeningResult> values) { return values.then(); }
    }
}

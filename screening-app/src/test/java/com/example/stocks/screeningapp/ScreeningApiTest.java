package com.example.stocks.screeningapp;

import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.Instant;
import java.util.Map;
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
}

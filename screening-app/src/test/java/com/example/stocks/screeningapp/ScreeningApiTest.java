package com.example.stocks.screeningapp;

import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.Map;

class ScreeningApiTest {
    @Test
    void returnsObservationPoolByRun() {
        var result = new ScreeningResult(9, 1, "600000", "浦发银行", 88.5, 1, Map.of("trend", .1), "趋势向上");
        WebTestClient.bindToController(new ScreeningController(new Repo(result), null)).build().get()
                .uri("/api/observation-pools/9").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$[0].symbol").isEqualTo("600000").jsonPath("$[0].rank").isEqualTo(1);
    }

    record Repo(ScreeningResult result) implements MarketDataRepository {
        public Flux<ScreeningResult> findResults(long runId) { return Flux.just(result); }
        public Flux<Security> findTargetSecurities() { return Flux.empty(); }
        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to, String version) { return Flux.empty(); }
        public Mono<DatasetBatch> findPublishedBatch(LocalDate date) { return Mono.empty(); }
        public Mono<Void> saveSecurities(Flux<Security> values) { return values.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> values) { return values.then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
        public Mono<Void> saveResults(Flux<ScreeningResult> values) { return values.then(); }
    }
}

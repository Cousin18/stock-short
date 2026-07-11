package com.example.stocks.screeningapp;

import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.stream.IntStream;

class BacktestApiTest {
    @Test
    void rejectsDefaultBacktestWithLessThanSixtyBars() {
        var controller = new BacktestController(new Repo(30));
        reactor.test.StepVerifier.create(controller.backtest(1, LocalDate.of(2026, 7, 10), "multifactor-v2"))
                .expectErrorMessage("insufficient history").verify();
    }

    @Test
    void returnsTPlusOneBacktestMetrics() {
        WebTestClient.bindToController(new BacktestController(new Repo())).build().post()
                .uri("/api/backtests?securityId=1&tradeDate=2026-07-10&mode=execution-check").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.firstEntryIndex").isEqualTo(1)
                .jsonPath("$.firstExitIndex").isEqualTo(2);
    }

    static final class Repo implements MarketDataRepository {
        private final int count;
        Repo() { this(8); }
        Repo(int count) { this.count = count; }
        public Mono<DatasetBatch> findPublishedBatch(LocalDate date) { return Mono.just(new DatasetBatch(1,"D1",date,BatchStatus.PUBLISHED,1,1, Instant.now())); }
        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to, String version) { return Flux.fromStream(IntStream.range(0,count).mapToObj(i -> { var p=BigDecimal.valueOf(10+i); return new DailyBar(id,LocalDate.of(2026,1,1).plusDays(i),p,p,p,p,100,BigDecimal.valueOf(1000),"T",1); })); }
        public Flux<Security> findTargetSecurities() { return Flux.empty(); }
        public Mono<Void> saveSecurities(Flux<Security> v) { return v.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> v) { return v.then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch b) { return Mono.just(b); }
        public Mono<Void> saveResults(Flux<ScreeningResult> v) { return v.then(); }
        public Flux<ScreeningResult> findResults(long id) { return Flux.empty(); }
    }
}

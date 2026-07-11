package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import com.example.stocks.crawler.MockMarketDataSource;
import com.example.stocks.data.MarketDataSink;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

class CrawlerApiTest {
    @Test
    void triggersCollectionAndReturnsPublishedDataset() {
        var sink = new Sink();
        var controller = new CrawlerController(new CrawlerPipeline(List.of(new MockMarketDataSource("MOCK_A", false)), sink, .8));
        WebTestClient.bindToController(controller).build().post()
                .uri("/api/crawler/jobs?tradeDate=2026-07-10").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("PUBLISHED")
                .jsonPath("$.datasetVersion").isEqualTo("2026-07-10-MOCK_A-R1");
    }

    static final class Sink implements MarketDataSink {
        public Mono<Void> saveSecurities(Flux<Security> values) { return values.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> values) { return values.then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
    }
}

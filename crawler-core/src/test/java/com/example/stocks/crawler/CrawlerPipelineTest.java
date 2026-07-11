package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSink;
import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CrawlerPipelineTest {
    @Test
    void fallsBackToSecondSourceAndPublishesValidBatch() {
        var date = LocalDate.of(2026, 7, 10);
        var sink = new RecordingSink();
        MarketDataSource failed = new FailingMarketDataSource("MOCK_A");
        var pipeline = new CrawlerPipeline(List.of(failed, new MockMarketDataSource("MOCK_B", false)), sink, 0.8);

        StepVerifier.create(pipeline.collect(date)).assertNext(batch -> {
            assertEquals(BatchStatus.PUBLISHED, batch.status());
            assertEquals("MOCK_B", sink.bars.getFirst().sourceCode());
        }).verifyComplete();
    }

    @Test
    void rejectsBatchContainingInvalidBars() {
        var pipeline = new CrawlerPipeline(List.of(new MockMarketDataSource("MOCK_BAD", true)), new RecordingSink(), 0.8);
        StepVerifier.create(pipeline.collect(LocalDate.of(2026, 7, 10)))
                .assertNext(batch -> assertEquals(BatchStatus.REJECTED, batch.status())).verifyComplete();
    }

    static final class RecordingSink implements MarketDataSink {
        final List<DailyBar> bars = new ArrayList<>();
        public Mono<Void> saveSecurities(Flux<Security> securities) { return securities.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> values) { return values.doOnNext(bars::add).then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
    }
}

package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSink;
import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CrawlerPipelineTest {
    @Test
    void persistsCompletedBatchesBeforeTheWholeSourceCompletes() {
        var delegate = new MockMarketDataSource("MOCK", false);
        MarketDataSource source = new MarketDataSource() {
            public String sourceCode() { return delegate.sourceCode(); }
            public Flux<Security> securities() { return delegate.securities(); }
            public Flux<DailyBar> dailyBars(LocalDate date) { return delegate.dailyBars(date); }
            public Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
                return Flux.concat(delegate.dailyBars(from), Flux.never());
            }
            public Flux<List<DailyBar>> dailyBarBatches(LocalDate from, LocalDate to) {
                return Flux.concat(delegate.dailyBars(from).collectList(), Mono.never());
            }
        };
        var sink = new RecordingSink();

        StepVerifier.create(new CrawlerPipeline(List.of(source), sink, .8).collectRange(
                        LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 10)))
                .thenAwait(Duration.ofMillis(100)).thenCancel().verify();

        assertEquals(2, sink.bars.size());
    }

    @Test
    void fallsBackToSecondSourceAndPublishesValidBatch() {
        var date = LocalDate.of(2026, 7, 10);
        var sink = new RecordingSink();
        MarketDataSource failed = new FailingMarketDataSource("MOCK_A");
        var pipeline = new CrawlerPipeline(List.of(failed, new MockMarketDataSource("MOCK_B", false)), sink, 0.8);

        StepVerifier.create(pipeline.collect(date)).assertNext(batch -> {
            assertEquals(BatchStatus.PUBLISHED, batch.status());
            assertEquals("MOCK_B", sink.bars.getFirst().sourceCode());
            assertEquals(2, sink.publishedBars.size());
        }).verifyComplete();
    }

    @Test
    void rejectsBatchContainingInvalidBars() {
        var pipeline = new CrawlerPipeline(List.of(new MockMarketDataSource("MOCK_BAD", true)), new RecordingSink(), 0.8);
        StepVerifier.create(pipeline.collect(LocalDate.of(2026, 7, 10)))
                .assertNext(batch -> assertEquals(BatchStatus.REJECTED, batch.status())).verifyComplete();
    }

    @Test
    void collectsHistoryRangeWithOneBulkSourceCall() {
        var calls = new AtomicInteger();
        var delegate = new MockMarketDataSource("MOCK", false);
        MarketDataSource source = new MarketDataSource() {
            public String sourceCode() { return delegate.sourceCode(); }
            public Flux<Security> securities() { return delegate.securities(); }
            public Flux<DailyBar> dailyBars(LocalDate date) { return delegate.dailyBars(date); }
            public Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
                calls.incrementAndGet();
                return Flux.concat(delegate.dailyBars(from), delegate.dailyBars(to));
            }
        };
        var sink = new RecordingSink();
        var pipeline = new CrawlerPipeline(List.of(source), sink, .8);

        StepVerifier.create(pipeline.collectRange(LocalDate.of(2026, 7, 9), LocalDate.of(2026, 7, 10)))
                .expectNextCount(2).verifyComplete();
        assertEquals(1, calls.get());
        assertEquals(4, sink.bars.size());
    }

    static final class RecordingSink implements MarketDataSink {
        final List<DailyBar> bars = new ArrayList<>();
        final List<DailyBar> publishedBars = new ArrayList<>();
        public Mono<Void> saveSecurities(Flux<Security> securities) { return securities.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> values) { return values.doOnNext(bars::add).then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
        public Mono<DatasetBatch> publishBatch(DatasetBatch batch, List<DailyBar> values) {
            publishedBars.addAll(values);
            return Mono.just(batch);
        }
    }
}

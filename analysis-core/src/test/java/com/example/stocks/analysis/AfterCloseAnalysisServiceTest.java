package com.example.stocks.analysis;

import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AfterCloseAnalysisServiceTest {
    @Test
    void filtersNonMainBoardIsolatesFailuresAndRanksCandidates() {
        var repo = new FakeRepository();
        var service = new AfterCloseAnalysisService(repo, new AnalysisConfig(80, 10, 2, 100_000));
        StepVerifier.create(service.run(7L, LocalDate.of(2026, 7, 10), "D1").collectList())
                .assertNext(results -> {
                    assertEquals(2, results.size());
                    assertEquals("600000", results.getFirst().symbol());
                    assertEquals(1, results.getFirst().rank());
                    assertEquals(2, results.stream().map(ScreeningResult::score).distinct().count());
                    assertEquals(25.8, results.getFirst().factors().get("closePrice"), .001);
                    assertEquals(2, results.stream().map(ScreeningResult::reasons).distinct().count());
                    org.junit.jupiter.api.Assertions.assertTrue(results.getFirst().reasons().contains("候选池"));
                    org.junit.jupiter.api.Assertions.assertTrue(results.getFirst().reasons().contains("MACD"));
                    assertEquals(2, repo.saved.size());
                }).verifyComplete();
    }

    @Test
    void excludesCloseEqualToMaximumPrice() {
        var service = new AfterCloseAnalysisService(new FakeRepository(), new AnalysisConfig(80, 10, 2, 100_000));
        StepVerifier.create(service.run(8L, LocalDate.of(2026, 7, 10), "D1", BigDecimal.valueOf(17.9)))
                .verifyComplete();
    }

    static final class FakeRepository implements MarketDataRepository {
        final List<ScreeningResult> saved = new ArrayList<>();
        public Flux<Security> findTargetSecurities() { return Flux.just(
                security(1, "600000", Board.MAIN, false), security(2, "000001", Board.MAIN, false),
                security(3, "300001", Board.CHINEXT, false), security(4, "600004", Board.MAIN, false)); }
        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to, String version) {
            if (id == 4) return Flux.error(new IllegalStateException("broken stock data"));
            return Flux.fromIterable(bars(id, 80));
        }
        public Mono<Void> saveResults(Flux<ScreeningResult> values) { return values.doOnNext(saved::add).then(); }
        public Mono<Void> saveSecurities(Flux<Security> securities) { return securities.then(); }
        public Mono<Void> saveDailyBars(Flux<DailyBar> bars) { return bars.then(); }
        public Mono<DatasetBatch> saveBatch(DatasetBatch batch) { return Mono.just(batch); }
        public Mono<DatasetBatch> findPublishedBatch(LocalDate date) { return Mono.just(new DatasetBatch(1,"D1",date,BatchStatus.PUBLISHED,2,2,Instant.now())); }
        public Flux<ScreeningResult> findResults(long runId) { return Flux.fromIterable(saved); }
    }

    private static Security security(long id, String symbol, Board board, boolean risk) {
        return new Security(id, symbol, symbol, Market.SSE, board, risk, true, LocalDate.of(2000, 1, 1));
    }

    private static List<DailyBar> bars(long id, int count) {
        var result = new ArrayList<DailyBar>();
        for (int i = 0; i < count; i++) {
            var close = BigDecimal.valueOf(10 + i * (id == 1 ? .2 : .1));
            result.add(new DailyBar(id, LocalDate.of(2026, 1, 1).plusDays(i), close, close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE), close, 1_000_000 + i * 50_000L,
                    close.multiply(BigDecimal.valueOf(1_000_000)), "TEST", 1));
        }
        return result;
    }
}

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
                    org.junit.jupiter.api.Assertions.assertTrue(results.getFirst().reasons().contains("亮点"));
                    org.junit.jupiter.api.Assertions.assertTrue(results.getFirst().reasons().contains("MACD"));
                    assertEquals(2, repo.saved.size());
                    assertEquals(LocalDate.of(2026, 7, 10), repo.eligibilityDate);
                    assertEquals(PriceMode.FORWARD_ADJUSTED, repo.requestedPriceMode);
                }).verifyComplete();
    }

    @Test
    void excludesCloseEqualToMaximumPrice() {
        var service = new AfterCloseAnalysisService(new FakeRepository(), new AnalysisConfig(80, 10, 2, 100_000));
        StepVerifier.create(service.run(8L, LocalDate.of(2026, 7, 10), "D1", BigDecimal.valueOf(17.9)))
                .verifyComplete();
    }

    @Test
    void excludesSecurityWhenLastBarIsBeforeTradeDate() {
        var service = new AfterCloseAnalysisService(new FakeRepository(true),
                new AnalysisConfig(80, 10, 2, 100_000));
        StepVerifier.create(service.run(9L, LocalDate.of(2026, 7, 10), "D1"))
                .verifyComplete();
    }

    @Test
    void breaksEqualScoresBySecurityId() {
        var repository = new FakeRepository(false, true);
        var service = new AfterCloseAnalysisService(repository, new AnalysisConfig(80, 10, 2, 100_000));

        StepVerifier.create(service.run(10L, LocalDate.of(2026, 7, 10), "D1").collectList())
                .assertNext(results -> {
                    assertEquals("600000", results.get(0).symbol());
                    assertEquals("000001", results.get(1).symbol());
                    assertEquals(results.get(0).score(), results.get(1).score());
                }).verifyComplete();
    }

    static final class FakeRepository implements MarketDataRepository {
        final List<ScreeningResult> saved = new ArrayList<>();
        private final boolean missingTargetDate;
        private final boolean tiedCandidates;
        private LocalDate eligibilityDate;
        private PriceMode requestedPriceMode;

        FakeRepository() { this(false, false); }

        FakeRepository(boolean missingTargetDate) { this(missingTargetDate, false); }

        FakeRepository(boolean missingTargetDate, boolean tiedCandidates) {
            this.missingTargetDate = missingTargetDate;
            this.tiedCandidates = tiedCandidates;
        }

        public Flux<Security> findTargetSecurities() { return tiedCandidates ? Flux.just(
                security(2, "000001", Board.MAIN, false), security(1, "600000", Board.MAIN, false)) : Flux.just(
                security(1, "600000", Board.MAIN, false), security(2, "000001", Board.MAIN, false),
                security(3, "300001", Board.CHINEXT, false), security(4, "600004", Board.MAIN, false)); }
        public Flux<Security> findTargetSecurities(LocalDate tradeDate) {
            eligibilityDate = tradeDate;
            return findTargetSecurities();
        }
        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to, String version) {
            if (id == 4) return Flux.error(new IllegalStateException("broken stock data"));
            return Flux.fromIterable(bars(id, 80, missingTargetDate ? to.minusDays(1) : to, tiedCandidates));
        }
        public Flux<DailyBar> findDailyBars(long id, LocalDate from, LocalDate to,
                                            String version, PriceMode priceMode) {
            requestedPriceMode = priceMode;
            return findDailyBars(id, from, to, version).map(bar -> bar.withPriceMode(priceMode));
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

    private static List<DailyBar> bars(long id, int count, LocalDate endDate, boolean tied) {
        var result = new ArrayList<DailyBar>();
        for (int i = 0; i < count; i++) {
            var close = BigDecimal.valueOf(10 + i * (tied || id == 1 ? .2 : .1));
            result.add(new DailyBar(id, endDate.minusDays(count - 1L).plusDays(i), close, close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE), close, 1_000_000 + i * 50_000L,
                    close.multiply(BigDecimal.valueOf(1_000_000)), "TEST", 1));
        }
        return result;
    }
}

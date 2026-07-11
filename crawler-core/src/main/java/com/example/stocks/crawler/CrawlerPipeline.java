package com.example.stocks.crawler;

import com.example.stocks.data.DefaultMarketDataValidator;
import com.example.stocks.data.MarketDataSink;
import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.BatchStatus;
import com.example.stocks.domain.DatasetBatch;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;

public final class CrawlerPipeline {
    private final List<MarketDataSource> sources;
    private final MarketDataSink sink;
    private final double minimumCoverage;
    private final DefaultMarketDataValidator validator = new DefaultMarketDataValidator();

    public CrawlerPipeline(List<MarketDataSource> sources, MarketDataSink sink, double minimumCoverage) {
        this.sources = List.copyOf(sources);
        this.sink = sink;
        this.minimumCoverage = minimumCoverage;
    }

    public Mono<DatasetBatch> collect(LocalDate tradeDate) {
        return collectRange(tradeDate, tradeDate).next()
                .switchIfEmpty(Mono.error(new IllegalStateException("all market data sources failed")));
    }

    public Flux<DatasetBatch> collectRange(LocalDate from, LocalDate to) {
        return Flux.fromIterable(sources)
                .concatMap(source -> collectRange(source, from, to).collectList().onErrorResume(e -> Mono.empty()))
                .next().flatMapMany(Flux::fromIterable)
                .switchIfEmpty(Flux.error(new IllegalStateException("all market data sources failed")));
    }

    private Flux<DatasetBatch> collectRange(MarketDataSource source, LocalDate from, LocalDate to) {
        return source.securities().collectList().flatMapMany(securities -> {
            var expected = (int) securities.stream().filter(validator::isTarget).count();
            return sink.saveSecurities(Flux.fromIterable(securities))
                    .then(source.dailyBarBatches(from, to)
                            .concatMap(bars -> saveValidBars(bars).thenReturn(bars))
                            .collect(CollectionSummary::new, (summary, bars) -> bars.forEach(bar -> {
                                var valid = validator.validate(bar).valid();
                                if (valid) {
                                    summary.counts.merge(bar.tradeDate(), 1, Integer::sum);
                                    summary.bars.computeIfAbsent(bar.tradeDate(), ignored -> new ArrayList<>()).add(bar);
                                }
                                else summary.invalidDates.add(bar.tradeDate());
                            })))
                    .flatMapMany(summary -> Flux.fromStream(from.datesUntil(to.plusDays(1)))
                            .filter(CrawlerPipeline::weekday)
                            .concatMap(date -> publish(source, date, expected,
                                    summary.counts.getOrDefault(date, 0), !summary.invalidDates.contains(date),
                                    summary.bars.getOrDefault(date, List.of()))));
        });
    }

    private Mono<Void> saveValidBars(List<com.example.stocks.domain.DailyBar> bars) {
        return sink.saveDailyBars(Flux.fromIterable(bars).filter(bar -> validator.validate(bar).valid()));
    }

    private Mono<DatasetBatch> publish(MarketDataSource source, LocalDate date, int expected,
                                       int actual, boolean valid, List<com.example.stocks.domain.DailyBar> bars) {
        var coverage = expected == 0 ? 0 : (double) actual / expected;
        var status = valid && coverage >= minimumCoverage ? BatchStatus.PUBLISHED : BatchStatus.REJECTED;
        var batch = new DatasetBatch(0, date + "-" + source.sourceCode() + "-R1", date, status,
                expected, actual, Instant.now());
        return sink.publishBatch(batch, bars);
    }

    private static final class CollectionSummary {
        private final Map<LocalDate, Integer> counts = new HashMap<>();
        private final Map<LocalDate, List<com.example.stocks.domain.DailyBar>> bars = new HashMap<>();
        private final java.util.Set<LocalDate> invalidDates = new HashSet<>();
    }

    private static boolean weekday(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }
}

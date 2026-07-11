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
import java.util.stream.Collectors;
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
        return Mono.zip(source.securities().collectList(), source.dailyBars(from, to).collectList()).flatMapMany(data -> {
            var securities = data.getT1();
            var bars = data.getT2();
            var expected = (int) securities.stream().filter(validator::isTarget).count();
            Map<LocalDate, List<com.example.stocks.domain.DailyBar>> byDate = bars.stream()
                    .collect(Collectors.groupingBy(com.example.stocks.domain.DailyBar::tradeDate));
            return sink.saveSecurities(Flux.fromIterable(securities))
                    .thenMany(Flux.fromStream(from.datesUntil(to.plusDays(1)))
                            .filter(CrawlerPipeline::weekday)
                            .concatMap(date -> publish(source, date, expected, byDate.getOrDefault(date, List.of()))));
        });
    }

    private Mono<DatasetBatch> publish(MarketDataSource source, LocalDate date, int expected,
                                       List<com.example.stocks.domain.DailyBar> bars) {
        var valid = bars.stream().allMatch(bar -> validator.validate(bar).valid());
        var coverage = expected == 0 ? 0 : (double) bars.size() / expected;
        var status = valid && coverage >= minimumCoverage ? BatchStatus.PUBLISHED : BatchStatus.REJECTED;
        var batch = new DatasetBatch(0, date + "-" + source.sourceCode() + "-R1", date, status,
                expected, bars.size(), Instant.now());
        if (status == BatchStatus.REJECTED) return sink.saveBatch(batch);
        return sink.saveDailyBars(Flux.fromIterable(bars)).then(sink.saveBatch(batch));
    }

    private static boolean weekday(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }
}

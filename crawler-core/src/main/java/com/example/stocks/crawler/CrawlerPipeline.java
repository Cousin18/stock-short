package com.example.stocks.crawler;

import com.example.stocks.data.DefaultMarketDataValidator;
import com.example.stocks.data.MarketDataSink;
import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.BatchStatus;
import com.example.stocks.domain.DatasetBatch;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.LocalDate;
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
        return Flux.fromIterable(sources).concatMap(source -> collect(source, tradeDate).onErrorResume(e -> Mono.empty())).next()
                .switchIfEmpty(Mono.error(new IllegalStateException("all market data sources failed")));
    }

    private Mono<DatasetBatch> collect(MarketDataSource source, LocalDate date) {
        return Mono.zip(source.securities().collectList(), source.dailyBars(date).collectList()).flatMap(data -> {
            var securities = data.getT1();
            var bars = data.getT2();
            var valid = bars.stream().allMatch(bar -> validator.validate(bar).valid());
            var expected = (int) securities.stream().filter(validator::isTarget).count();
            var coverage = expected == 0 ? 0 : (double) bars.size() / expected;
            var status = valid && coverage >= minimumCoverage ? BatchStatus.PUBLISHED : BatchStatus.REJECTED;
            var version = date + "-" + source.sourceCode() + "-R1";
            var batch = new DatasetBatch(0, version, date, status, expected, bars.size(), Instant.now());
            if (status == BatchStatus.REJECTED) return sink.saveBatch(batch);
            return sink.saveSecurities(Flux.fromIterable(securities))
                    .then(sink.saveDailyBars(Flux.fromIterable(bars)))
                    .then(sink.saveBatch(batch));
        });
    }
}

package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.Duration;
import java.util.ArrayList;

public final class EastMoneyMarketDataSource implements MarketDataSource {
    private static final String SNAPSHOT_PATH = "/api/qt/clist/get";
    private static final String KLINE_PATH = "/api/qt/stock/kline/get";
    private final LocalDate snapshotDate;
    private final Mono<EastMoneySnapshot> snapshot;
    private final WebClient historyClient;
    private final int historyConcurrency;
    private final Duration requestInterval;

    public EastMoneyMarketDataSource(WebClient webClient, LocalDate snapshotDate) {
        this(webClient, webClient, snapshotDate, 4, Duration.ZERO);
    }

    public EastMoneyMarketDataSource(WebClient snapshotClient, WebClient historyClient,
                                     LocalDate snapshotDate, int historyConcurrency) {
        this(snapshotClient, historyClient, snapshotDate, historyConcurrency, Duration.ZERO);
    }

    public EastMoneyMarketDataSource(WebClient snapshotClient, WebClient historyClient,
                                     LocalDate snapshotDate, int historyConcurrency, Duration requestInterval) {
        this.snapshotDate = snapshotDate;
        this.historyClient = historyClient;
        this.historyConcurrency = historyConcurrency;
        this.requestInterval = requestInterval;
        this.snapshot = snapshotPage(snapshotClient, 1).flatMap(first -> {
            var parser = new EastMoneyResponseParser();
            int pages = Math.max(1, (parser.total(first) + 99) / 100);
            return Flux.range(2, pages - 1)
                    .concatMap(page -> Mono.delay(requestInterval).then(snapshotPage(snapshotClient, page)))
                    .startWith(first).map(body -> parser.parse(body, snapshotDate))
                    .reduce(new EastMoneySnapshot(new ArrayList<>(), new ArrayList<>()), EastMoneyMarketDataSource::merge);
        }).cache();
    }

    private static Mono<String> snapshotPage(WebClient client, int page) {
        return client.get().uri(builder -> builder.path(SNAPSHOT_PATH)
                        .queryParam("pn", page).queryParam("pz", 100).queryParam("po", 1)
                        .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                        .queryParam("fid", "f3").queryParam("fs", "m:0+t:6,m:1+t:2")
                        .queryParam("fields", "f2,f5,f6,f12,f14,f15,f16,f17").build())
                .retrieve().bodyToMono(String.class).retry(2);
    }

    private static EastMoneySnapshot merge(EastMoneySnapshot left, EastMoneySnapshot right) {
        left.securities().addAll(right.securities());
        left.bars().addAll(right.bars());
        return left;
    }

    @Override public String sourceCode() { return "EASTMONEY"; }

    @Override public Flux<Security> securities() {
        return snapshot.flatMapMany(data -> Flux.fromIterable(data.securities()));
    }

    @Override public Flux<DailyBar> dailyBars(LocalDate tradeDate) {
        if (snapshotDate.equals(tradeDate)) return snapshot.flatMapMany(data -> Flux.fromIterable(data.bars()));
        return dailyBars(tradeDate, tradeDate);
    }

    @Override public Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
        if (snapshotDate.equals(from) && from.equals(to)) return dailyBars(from);
        return snapshot.flatMapMany(data -> Flux.fromIterable(data.securities()))
                .delayElements(requestInterval)
                .flatMap(security -> historicalBars(security, from, to), historyConcurrency);
    }

    private Flux<DailyBar> historicalBars(Security security, LocalDate from, LocalDate to) {
        var secid = (security.market().name().equals("SSE") ? "1." : "0.") + security.symbol();
        return historyClient.get().uri(builder -> builder.path(KLINE_PATH)
                        .queryParam("secid", secid).queryParam("klt", 101).queryParam("fqt", 0)
                        .queryParam("beg", compact(from)).queryParam("end", compact(to))
                        .queryParam("fields1", "f1,f2,f3,f4,f5,f6")
                        .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                        .build())
                .retrieve().bodyToMono(String.class)
                .map(body -> new EastMoneyResponseParser().parseKlines(body)).retry(2)
                .onErrorReturn(java.util.List.of()).flatMapMany(Flux::fromIterable)
                .filter(bar -> !bar.tradeDate().isBefore(from) && !bar.tradeDate().isAfter(to));
    }

    private static String compact(LocalDate date) { return date.toString().replace("-", ""); }
}

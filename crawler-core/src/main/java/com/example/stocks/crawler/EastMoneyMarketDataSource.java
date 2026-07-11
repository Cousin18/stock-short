package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

public final class EastMoneyMarketDataSource implements MarketDataSource {
    private static final String SNAPSHOT_PATH = "/api/qt/clist/get";
    private static final String KLINE_PATH = "/api/qt/stock/kline/get";
    private final LocalDate snapshotDate;
    private final Mono<EastMoneySnapshot> snapshot;
    private final WebClient historyClient;
    private final int historyConcurrency;

    public EastMoneyMarketDataSource(WebClient webClient, LocalDate snapshotDate) {
        this(webClient, webClient, snapshotDate, 4);
    }

    public EastMoneyMarketDataSource(WebClient snapshotClient, WebClient historyClient,
                                     LocalDate snapshotDate, int historyConcurrency) {
        this.snapshotDate = snapshotDate;
        this.historyClient = historyClient;
        this.historyConcurrency = historyConcurrency;
        this.snapshot = snapshotClient.get().uri(builder -> builder.path(SNAPSHOT_PATH)
                        .queryParam("pn", 1).queryParam("pz", 6000).queryParam("po", 1)
                        .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                        .queryParam("fid", "f3").queryParam("fs", "m:0+t:6,m:1+t:2")
                        .queryParam("fields", "f2,f5,f6,f12,f14,f15,f16,f17").build())
                .retrieve().bodyToMono(String.class)
                .map(body -> new EastMoneyResponseParser().parse(body, snapshotDate)).cache();
    }

    @Override public String sourceCode() { return "EASTMONEY"; }

    @Override public Flux<Security> securities() {
        return snapshot.flatMapMany(data -> Flux.fromIterable(data.securities()));
    }

    @Override public Flux<DailyBar> dailyBars(LocalDate tradeDate) {
        if (snapshotDate.equals(tradeDate)) return snapshot.flatMapMany(data -> Flux.fromIterable(data.bars()));
        return snapshot.flatMapMany(data -> Flux.fromIterable(data.securities()))
                .flatMap(security -> historicalBar(security, tradeDate), historyConcurrency);
    }

    private Flux<DailyBar> historicalBar(Security security, LocalDate date) {
        var compactDate = date.toString().replace("-", "");
        var secid = (security.market().name().equals("SSE") ? "1." : "0.") + security.symbol();
        return historyClient.get().uri(builder -> builder.path(KLINE_PATH)
                        .queryParam("secid", secid).queryParam("klt", 101).queryParam("fqt", 0)
                        .queryParam("beg", compactDate).queryParam("end", compactDate)
                        .queryParam("fields1", "f1,f2,f3,f4,f5,f6")
                        .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                        .build())
                .retrieve().bodyToMono(String.class)
                .flatMapMany(body -> Flux.fromIterable(new EastMoneyResponseParser().parseKlines(body)))
                .filter(bar -> bar.tradeDate().equals(date));
    }
}

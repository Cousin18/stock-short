package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.Duration;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;

public final class EastMoneyMarketDataSource implements MarketDataSource {
    private static final System.Logger LOG = System.getLogger(EastMoneyMarketDataSource.class.getName());
    private static final String SNAPSHOT_PATH = "/api/qt/clist/get";
    private static final String KLINE_PATH = "/api/qt/stock/kline/get";
    private static final String RISK_SNAPSHOT_PATH = "/api/qt/ulist.np/get";
    private final LocalDate snapshotDate;
    private final Mono<EastMoneySnapshot> snapshot;
    private final CrawlerHttpClient historyClient;
    private final int historyConcurrency;
    private final Duration requestInterval;
    private final Flux<Security> knownSecurities;

    public EastMoneyMarketDataSource(WebClient webClient, LocalDate snapshotDate) {
        this(webClient, webClient, snapshotDate, 4, Duration.ZERO, Flux.empty());
    }

    public EastMoneyMarketDataSource(WebClient snapshotClient, WebClient historyClient,
                                     LocalDate snapshotDate, int historyConcurrency) {
        this(snapshotClient, historyClient, snapshotDate, historyConcurrency, Duration.ZERO, Flux.empty());
    }

    public EastMoneyMarketDataSource(WebClient snapshotClient, WebClient historyClient,
                                     LocalDate snapshotDate, int historyConcurrency, Duration requestInterval) {
        this(snapshotClient, historyClient, snapshotDate, historyConcurrency, requestInterval, Flux.empty());
    }

    public EastMoneyMarketDataSource(WebClient snapshotClient, WebClient historyClient,
                                     LocalDate snapshotDate, int historyConcurrency, Duration requestInterval,
                                     Flux<Security> knownSecurities) {
        this.snapshotDate = snapshotDate;
        this.historyClient = new CrawlerHttpClient(historyClient, requestInterval, 2);
        this.historyConcurrency = historyConcurrency;
        this.requestInterval = requestInterval;
        this.knownSecurities = knownSecurities.cache();
        this.snapshot = snapshotPage(snapshotClient, 1).flatMap(first -> {
            var parser = new EastMoneyResponseParser();
            int pages = Math.max(1, (parser.total(first) + 99) / 100);
            return Flux.range(2, pages - 1)
                    .concatMap(page -> Mono.delay(requestInterval).then(snapshotPage(snapshotClient, page)))
                    .startWith(first).map(body -> parser.parse(body, snapshotDate))
                    .reduce(new EastMoneySnapshot(new ArrayList<>(), new ArrayList<>()), EastMoneyMarketDataSource::merge);
        }).onErrorResume(error -> this.knownSecurities.buffer(50)
                .concatMap(batch -> Mono.delay(requestInterval).then(riskSnapshot(snapshotClient, batch)))
                .map(body -> new EastMoneyResponseParser().parse(body, snapshotDate))
                .reduce(new EastMoneySnapshot(new ArrayList<>(), new ArrayList<>()), EastMoneyMarketDataSource::merge)).cache();
    }

    private static Mono<String> riskSnapshot(WebClient client, java.util.List<Security> securities) {
        var secids = securities.stream().map(EastMoneyMarketDataSource::secid).collect(java.util.stream.Collectors.joining(","));
        return client.get().uri(builder -> builder.path(RISK_SNAPSHOT_PATH)
                        .queryParam("fltt", 2).queryParam("invt", 2).queryParam("secids", secids)
                        .queryParam("ut", "fa5fd1943c7b386f172d6893dbfba10b")
                        .queryParam("fields", "f2,f5,f6,f8,f12,f14,f15,f16,f17,f20,f21").build())
                .retrieve().bodyToMono(String.class).retry(2);
    }

    private static Mono<String> snapshotPage(WebClient client, int page) {
        return client.get().uri(builder -> builder.path(SNAPSHOT_PATH)
                        .queryParam("pn", page).queryParam("pz", 100).queryParam("po", 1)
                        .queryParam("np", 1).queryParam("fltt", 2).queryParam("invt", 2)
                        .queryParam("fid", "f3").queryParam("fs", "m:0+t:6,m:1+t:2")
                        .queryParam("ut", "fa5fd1943c7b386f172d6893dbfba10b")
                        .queryParam("fields", "f2,f5,f6,f8,f12,f14,f15,f16,f17,f20,f21").build())
                .retrieve().bodyToMono(String.class).retry(2);
    }

    private static EastMoneySnapshot merge(EastMoneySnapshot left, EastMoneySnapshot right) {
        left.securities().addAll(right.securities());
        left.bars().addAll(right.bars());
        return left;
    }

    @Override public String sourceCode() { return "EASTMONEY"; }

    @Override public Flux<Security> securities() {
        return knownSecurities.switchIfEmpty(snapshot.flatMapMany(data -> Flux.fromIterable(data.securities())));
    }

    @Override public Flux<DailyBar> dailyBars(LocalDate tradeDate) {
        if (snapshotDate.equals(tradeDate)) return snapshot.flatMapMany(data -> Flux.fromIterable(data.bars()));
        return dailyBars(tradeDate, tradeDate);
    }

    @Override public Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
        return dailyBarBatches(from, to).flatMapIterable(bars -> bars);
    }

    @Override public Flux<java.util.List<DailyBar>> dailyBarBatches(LocalDate from, LocalDate to) {
        if (snapshotDate.equals(from) && from.equals(to)) return dailyBars(from).collectList().flux();
        return securities()
                .flatMap(security -> historicalBars(security, from, to).collectList(), historyConcurrency)
                .filter(bars -> !bars.isEmpty());
    }

    private Flux<DailyBar> historicalBars(Security security, LocalDate from, LocalDate to) {
        var secid = secid(security);
        var uri = UriComponentsBuilder.fromPath(KLINE_PATH)
                        .queryParam("secid", secid).queryParam("klt", 101).queryParam("fqt", 0)
                        .queryParam("beg", compact(from)).queryParam("end", compact(to))
                        .queryParam("lmt", 365).queryParam("ut", "fa5fd1943c7b386f172d6893dbfba10b")
                        .queryParam("fields1", "f1,f2,f3,f4,f5,f6")
                        .queryParam("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                        .build().toUriString();
        return historyClient.get(uri)
                .map(body -> new String(body, StandardCharsets.UTF_8))
                .map(body -> new EastMoneyResponseParser().parseKlines(body))
                .doOnNext(bars -> LOG.log(System.Logger.Level.INFO,
                        "历史K线采集成功 symbol={0} from={1} to={2} bars={3}",
                        security.symbol(), from, to, bars.size()))
                .doOnError(error -> LOG.log(System.Logger.Level.WARNING,
                        "历史K线采集失败 symbol={0} from={1} to={2}: {3}",
                        security.symbol(), from, to, error.toString()))
                .onErrorReturn(java.util.List.of()).flatMapMany(Flux::fromIterable)
                .filter(bar -> !bar.tradeDate().isBefore(from) && !bar.tradeDate().isAfter(to));
    }

    private static String compact(LocalDate date) { return date.toString().replace("-", ""); }
    private static String secid(Security security) {
        return (security.market().name().equals("SSE") ? "1." : "0.") + security.symbol();
    }
}

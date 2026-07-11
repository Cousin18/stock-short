package com.example.stocks.crawler;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import com.example.stocks.domain.*;

import java.time.LocalDate;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EastMoneyMarketDataSourceTest {
    @Test
    void releasesAHistoricalRequestThatNeverResponds() {
        var history = WebClient.builder().exchangeFunction(request -> Mono.never()).build();
        var known = Flux.just(new Security(600000, "600000", "浦发银行", Market.SSE, Board.MAIN,
                false, true, LocalDate.of(1999, 1, 1)));
        var source = new EastMoneyMarketDataSource(history, history, LocalDate.of(2026, 7, 10), 1,
                Duration.ZERO, known);

        StepVerifier.withVirtualTime(() -> source.dailyBars(LocalDate.of(2026, 7, 9)))
                .thenAwait(Duration.ofSeconds(46)).verifyComplete();
    }

    @Test
    void loadsHistoryFromKnownSecuritiesWithoutCallingSnapshotEndpoints() {
        var snapshotCalls = new AtomicInteger();
        var blocked = WebClient.builder().exchangeFunction(request -> {
            snapshotCalls.incrementAndGet();
            return Mono.error(new IllegalStateException("blocked"));
        }).build();
        var history = WebClient.builder().exchangeFunction(request -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", "application/json")
                .body("{\"data\":{\"code\":\"600000\",\"klines\":[\"2026-07-09,10,10.5,11,9.8,100,1050,1,2,0.2,3.5\"]}}")
                .build())).build();
        var known = Flux.just(new Security(600000, "600000", "浦发银行", Market.SSE, Board.MAIN,
                false, true, LocalDate.of(1999, 1, 1)));
        var source = new EastMoneyMarketDataSource(blocked, history, LocalDate.of(2026, 7, 10), 1,
                java.time.Duration.ZERO, known);

        assertEquals(1, source.securities().count().block());
        assertEquals("3.5", source.dailyBars(LocalDate.of(2026, 7, 9)).blockFirst().turnoverRate().toPlainString());
        assertEquals(0, snapshotCalls.get());
    }

    @Test
    void fallsBackToBatchedKnownSecuritiesWhenListEndpointFails() {
        var requests = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            requests.incrementAndGet();
            if (request.url().getPath().contains("clist")) return Mono.error(new IllegalStateException("blocked"));
            var body = "{\"data\":{\"diff\":[{\"f12\":\"600000\",\"f14\":\"浦发银行\",\"f2\":10.5,\"f17\":10,\"f15\":11,\"f16\":9.8,\"f5\":100,\"f6\":1050,\"f8\":2.35,\"f20\":300000000000,\"f21\":250000000000}]}}";
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json").body(body).build());
        }).build();
        var known = Flux.just(new Security(600000, "600000", "浦发银行", Market.SSE, Board.MAIN, false, true, LocalDate.of(1999, 1, 1)));

        var bars = new EastMoneyMarketDataSource(webClient, webClient, LocalDate.of(2026, 7, 10), 1,
                java.time.Duration.ZERO, known).dailyBars(LocalDate.of(2026, 7, 10)).collectList().block();

        assertEquals(1, bars.size());
        assertEquals("2.35", bars.getFirst().turnoverRate().toPlainString());
        assertEquals(4, requests.get());
    }

    @Test
    void retriesSnapshotPageTwice() {
        var requests = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            if (requests.incrementAndGet() < 3) return Mono.error(new IllegalStateException("network"));
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body("{\"data\":{\"total\":1,\"diff\":[{\"f12\":\"600000\",\"f14\":\"浦发银行\",\"f2\":10.5,\"f17\":10,\"f15\":11,\"f16\":9.8,\"f5\":100,\"f6\":1050}]}}").build());
        }).build();

        assertEquals(1, new EastMoneyMarketDataSource(webClient, LocalDate.of(2026, 7, 10)).securities().count().block());
        assertEquals(3, requests.get());
    }

    @Test
    void loadsEverySnapshotPageReportedByEastMoney() {
        var requests = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            requests.incrementAndGet();
            var secondPage = request.url().getQuery().contains("pn=2");
            var quote = secondPage
                    ? "{\"f12\":\"000001\",\"f14\":\"平安银行\",\"f2\":12.8,\"f17\":12,\"f15\":13,\"f16\":11.5,\"f5\":200,\"f6\":2500}"
                    : "{\"f12\":\"600000\",\"f14\":\"浦发银行\",\"f2\":10.5,\"f17\":10,\"f15\":11,\"f16\":9.8,\"f5\":100,\"f6\":1050}";
            var body = "{\"data\":{\"total\":101,\"diff\":[" + quote + "]}}";
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body(body).build());
        }).build();

        var securities = new EastMoneyMarketDataSource(webClient, LocalDate.of(2026, 7, 10)).securities().collectList().block();

        assertEquals(2, securities.size());
        assertEquals(2, requests.get());
    }

    @Test
    void sharesOneSnapshotRequestBetweenSecuritiesAndBars() {
        var requests = new AtomicInteger();
        var body = """
                {"data":{"diff":[{"f12":"600000","f14":"浦发银行","f2":10.5,
                "f17":10,"f15":11,"f16":9.8,"f5":100,"f6":1050}]}}
                """;
        var webClient = WebClient.builder().exchangeFunction(request -> {
            requests.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body(body).build());
        }).build();
        var source = new EastMoneyMarketDataSource(webClient, LocalDate.of(2026, 7, 10));

        assertEquals(1, source.securities().count().block());
        assertEquals(1, source.dailyBars(LocalDate.of(2026, 7, 10)).count().block());
        assertEquals(1, requests.get());
    }

    @Test
    void loadsHistoricalBarsFromPerSecurityKlines() {
        var requests = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            requests.incrementAndGet();
            var query = request.url().getQuery();
            var body = request.url().getPath().contains("clist")
                    ? """
                      {"data":{"diff":[
                        {"f12":"600000","f14":"浦发银行","f2":10.5,"f17":10,"f15":11,"f16":9.8,"f5":100,"f6":1050},
                        {"f12":"000001","f14":"平安银行","f2":12.8,"f17":12,"f15":13,"f16":11.5,"f5":200,"f6":2500}
                      ]}}
                      """
                    : query.contains("1.600000")
                        ? "{\"data\":{\"code\":\"600000\",\"klines\":[\"2026-07-09,10,10.5,11,9.8,100,1050\"]}}"
                        : "{\"data\":{\"code\":\"000001\",\"klines\":[\"2026-07-09,12,12.8,13,11.5,200,2500\"]}}";
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body(body).build());
        }).build();
        var source = new EastMoneyMarketDataSource(webClient, LocalDate.of(2026, 7, 10));

        assertEquals(2, source.dailyBars(LocalDate.of(2026, 7, 9)).count().block());
        assertEquals(3, requests.get());
    }

    @Test
    void loadsDateRangeWithOneRequestPerSecurity() {
        var requests = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            requests.incrementAndGet();
            var body = request.url().getPath().contains("clist")
                    ? "{\"data\":{\"total\":2,\"diff\":[{\"f12\":\"600000\",\"f14\":\"浦发银行\",\"f2\":10.5,\"f17\":10,\"f15\":11,\"f16\":9.8,\"f5\":100,\"f6\":1050},{\"f12\":\"000001\",\"f14\":\"平安银行\",\"f2\":12.8,\"f17\":12,\"f15\":13,\"f16\":11.5,\"f5\":200,\"f6\":2500}]}}"
                    : request.url().getQuery().contains("1.600000")
                        ? "{\"data\":{\"code\":\"600000\",\"klines\":[\"2026-07-08,10,10.2,10.3,9.9,100,1020\",\"2026-07-09,10.2,10.5,11,10,110,1155\"]}}"
                        : "{\"data\":{\"code\":\"000001\",\"klines\":[\"2026-07-08,12,12.2,12.3,11.9,200,2440\",\"2026-07-09,12.2,12.8,13,12,210,2688\"]}}";
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json").body(body).build());
        }).build();
        var source = new EastMoneyMarketDataSource(webClient, LocalDate.of(2026, 7, 10));

        assertEquals(4, source.dailyBars(LocalDate.of(2026, 7, 8), LocalDate.of(2026, 7, 9)).count().block());
        assertEquals(3, requests.get());
    }

    @Test
    void isolatesOneSecurityAfterThreeFailedAttempts() {
        var requests = new AtomicInteger();
        var webClient = WebClient.builder().exchangeFunction(request -> {
            requests.incrementAndGet();
            if (request.url().getPath().contains("clist")) {
                return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json").body(
                        "{\"data\":{\"total\":2,\"diff\":[{\"f12\":\"600000\",\"f14\":\"浦发银行\",\"f2\":10.5,\"f17\":10,\"f15\":11,\"f16\":9.8,\"f5\":100,\"f6\":1050},{\"f12\":\"000001\",\"f14\":\"平安银行\",\"f2\":12.8,\"f17\":12,\"f15\":13,\"f16\":11.5,\"f5\":200,\"f6\":2500}]}}"
                ).build());
            }
            if (request.url().getQuery().contains("1.600000")) return Mono.error(new java.io.IOException("connection reset"));
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body("{\"data\":{\"code\":\"000001\",\"klines\":[\"2026-07-09,12,12.8,13,11.5,200,2500\"]}}").build());
        }).build();
        var source = new EastMoneyMarketDataSource(webClient, LocalDate.of(2026, 7, 10));

        assertEquals(1, source.dailyBars(LocalDate.of(2026, 7, 9)).count().block());
        assertEquals(5, requests.get());
    }
}

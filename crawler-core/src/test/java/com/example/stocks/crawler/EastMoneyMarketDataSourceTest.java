package com.example.stocks.crawler;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EastMoneyMarketDataSourceTest {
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
}

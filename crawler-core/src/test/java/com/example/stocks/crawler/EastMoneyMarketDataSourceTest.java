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
}

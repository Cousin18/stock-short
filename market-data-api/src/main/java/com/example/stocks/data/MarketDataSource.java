package com.example.stocks.data;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;

import java.time.LocalDate;

public interface MarketDataSource {
    String sourceCode();
    Flux<Security> securities();
    Flux<DailyBar> dailyBars(LocalDate tradeDate);
    default Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
        return Flux.fromStream(from.datesUntil(to.plusDays(1))).concatMap(this::dailyBars);
    }
}

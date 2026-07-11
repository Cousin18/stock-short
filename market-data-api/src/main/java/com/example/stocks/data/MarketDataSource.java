package com.example.stocks.data;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;

import java.time.LocalDate;

public interface MarketDataSource {
    String sourceCode();
    Flux<Security> securities();
    Flux<DailyBar> dailyBars(LocalDate tradeDate);
}

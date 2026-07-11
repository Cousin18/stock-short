package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;

import java.time.LocalDate;

public final class FailingMarketDataSource implements MarketDataSource {
    private final String sourceCode;
    public FailingMarketDataSource(String sourceCode) { this.sourceCode = sourceCode; }
    @Override public String sourceCode() { return sourceCode; }
    @Override public Flux<Security> securities() { return Flux.error(new IllegalStateException("simulated source failure")); }
    @Override public Flux<DailyBar> dailyBars(LocalDate tradeDate) { return Flux.error(new IllegalStateException("simulated source failure")); }
}

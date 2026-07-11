package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.Board;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class MockMarketDataSource implements MarketDataSource {
    private final String sourceCode;
    private final boolean invalid;

    public MockMarketDataSource(String sourceCode, boolean invalid) {
        this.sourceCode = sourceCode;
        this.invalid = invalid;
    }

    @Override public String sourceCode() { return sourceCode; }

    @Override
    public Flux<Security> securities() {
        return Flux.just(
                new Security(1, "600000", "浦发银行", Market.SSE, Board.MAIN, false, true, LocalDate.of(1999, 11, 10)),
                new Security(2, "000001", "平安银行", Market.SZSE, Board.MAIN, false, true, LocalDate.of(1991, 4, 3)),
                new Security(3, "300001", "特锐德", Market.SZSE, Board.CHINEXT, false, true, LocalDate.of(2009, 10, 30)));
    }

    @Override
    public Flux<DailyBar> dailyBars(LocalDate tradeDate) {
        var high = invalid ? bd("9") : bd("11");
        return Flux.just(
                new DailyBar(1, tradeDate, bd("10"), high, bd("9"), bd("10.5"), 1_000_000, bd("10500000"), sourceCode, 1),
                new DailyBar(2, tradeDate, bd("12"), bd("13"), bd("11.5"), bd("12.8"), 2_000_000, bd("25000000"), sourceCode, 1));
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }
}

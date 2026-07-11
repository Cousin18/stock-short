package com.example.stocks.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

public record DailyBar(long securityId, LocalDate tradeDate, BigDecimal open, BigDecimal high,
                       BigDecimal low, BigDecimal close, long volume, BigDecimal amount,
                       String sourceCode, int revision, BigDecimal turnoverRate,
                       BigDecimal totalMarketCap, BigDecimal circulatingMarketCap, PriceMode priceMode) {
    public DailyBar {
        Objects.requireNonNull(priceMode, "priceMode");
    }

    public DailyBar(long securityId, LocalDate tradeDate, BigDecimal open, BigDecimal high,
                    BigDecimal low, BigDecimal close, long volume, BigDecimal amount,
                    String sourceCode, int revision) {
        this(securityId, tradeDate, open, high, low, close, volume, amount, sourceCode, revision,
                null, null, null, PriceMode.RAW);
    }

    public DailyBar(long securityId, LocalDate tradeDate, BigDecimal open, BigDecimal high,
                    BigDecimal low, BigDecimal close, long volume, BigDecimal amount,
                    String sourceCode, int revision, BigDecimal turnoverRate,
                    BigDecimal totalMarketCap, BigDecimal circulatingMarketCap) {
        this(securityId, tradeDate, open, high, low, close, volume, amount, sourceCode, revision,
                turnoverRate, totalMarketCap, circulatingMarketCap, PriceMode.RAW);
    }

    public DailyBar withPriceMode(PriceMode mode) {
        return new DailyBar(securityId, tradeDate, open, high, low, close, volume, amount, sourceCode,
                revision, turnoverRate, totalMarketCap, circulatingMarketCap, mode);
    }
}

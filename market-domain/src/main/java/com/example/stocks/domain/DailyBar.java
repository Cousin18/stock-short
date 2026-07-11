package com.example.stocks.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DailyBar(long securityId, LocalDate tradeDate, BigDecimal open, BigDecimal high,
                       BigDecimal low, BigDecimal close, long volume, BigDecimal amount,
                       String sourceCode, int revision) {}

package com.example.stocks.data;

import com.example.stocks.domain.Board;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.Security;

public final class DefaultMarketDataValidator {
    public ValidationResult validate(DailyBar bar) {
        if (bar.volume() < 0 || bar.amount().signum() < 0) return ValidationResult.failed("volume and amount must be non-negative");
        if (bar.high().compareTo(bar.open().max(bar.close()).max(bar.low())) < 0) return ValidationResult.failed("high is below OHLC maximum");
        if (bar.low().compareTo(bar.open().min(bar.close()).min(bar.high())) > 0) return ValidationResult.failed("low is above OHLC minimum");
        return ValidationResult.ok();
    }

    public boolean isTarget(Security security) {
        return security.board() == Board.MAIN && (security.market() == Market.SSE || security.market() == Market.SZSE);
    }
}

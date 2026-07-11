package com.example.stocks.data;

import com.example.stocks.domain.Board;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.Security;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketDataValidatorTest {
    private final DefaultMarketDataValidator validator = new DefaultMarketDataValidator();

    @Test
    void rejectsInvalidOhlcAndNegativeVolume() {
        var bar = new DailyBar(1L, LocalDate.of(2026, 7, 10), bd("10"), bd("9"), bd("8"), bd("11"), -1, bd("1000"), "MOCK_A", 1);
        assertFalse(validator.validate(bar).valid());
    }

    @Test
    void acceptsValidDailyBar() {
        var bar = new DailyBar(1L, LocalDate.of(2026, 7, 10), bd("10"), bd("12"), bd("9"), bd("11"), 100, bd("1100"), "MOCK_A", 1);
        assertTrue(validator.validate(bar).valid());
    }

    @Test
    void onlyShanghaiAndShenzhenMainBoardsAreInScope() {
        assertTrue(validator.isTarget(new Security(1L, "600000", "浦发银行", Market.SSE, Board.MAIN, false, true, LocalDate.of(1999, 11, 10))));
        assertFalse(validator.isTarget(new Security(2L, "300001", "特锐德", Market.SZSE, Board.CHINEXT, false, true, LocalDate.of(2009, 10, 30))));
        assertFalse(validator.isTarget(new Security(3L, "430047", "诺思兰德", Market.BSE, Board.BEIJING, false, true, LocalDate.of(2020, 11, 24))));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}

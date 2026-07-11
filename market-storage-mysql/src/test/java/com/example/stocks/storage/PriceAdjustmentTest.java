package com.example.stocks.storage;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.PriceMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PriceAdjustmentTest {
    @Test
    void appliesVisibleFactorAndMarksAdjustedMode() {
        var raw = new DailyBar(1, LocalDate.of(2026, 7, 9), decimal("20"), decimal("21"),
                decimal("19"), decimal("20"), 100, decimal("2000"), "TEST", 1);

        var adjusted = MySqlMarketRepository.adjust(raw, decimal("0.5"), decimal("1.0"));

        assertEquals(decimal("10.0000"), adjusted.close());
        assertEquals(PriceMode.FORWARD_ADJUSTED, adjusted.priceMode());
        assertEquals(raw.volume(), adjusted.volume());
        assertEquals(raw.amount(), adjusted.amount());
    }

    @Test
    void rejectsInvalidFactor() {
        var raw = new DailyBar(1, LocalDate.of(2026, 7, 9), BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.TEN, BigDecimal.TEN, 100, decimal("1000"), "TEST", 1);
        assertThrows(IllegalArgumentException.class,
                () -> MySqlMarketRepository.adjust(raw, BigDecimal.ZERO, BigDecimal.ONE));
    }

    private static BigDecimal decimal(String value) {
        return new BigDecimal(value);
    }
}

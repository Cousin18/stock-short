package com.example.stocks.crawlerapp;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BaoStockJobServiceTest {
    @Test
    void buildsAParameterSafeCommand() {
        var service = new BaoStockJobService("python", "tools/baostock_bootstrap.py", ".");

        assertEquals(List.of("python", "tools/baostock_bootstrap.py", "--start", "2025-01-01",
                "--end", "2026-07-10"), service.command(
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 7, 10)));
    }
}

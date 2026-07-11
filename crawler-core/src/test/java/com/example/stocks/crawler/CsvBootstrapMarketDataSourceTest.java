package com.example.stocks.crawler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvBootstrapMarketDataSourceTest {
    @Test
    void readsNormalizedBaoStockExport(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("securities.csv"), """
                id,symbol,name,market,board,risk_warning,listed,listed_on
                600000,600000,浦发银行,SSE,MAIN,false,true,1999-11-10
                """);
        Files.writeString(directory.resolve("daily-bars.csv"), """
                security_id,trade_date,open,high,low,close,volume,amount,source_code,revision
                600000,2026-07-09,8.97,9.01,8.87,8.98,49029700,438686946.00,BAOSTOCK,1
                600000,2026-07-10,8.98,9.10,8.95,9.05,50000000,450000000.00,BAOSTOCK,1
                """);
        var source = new CsvBootstrapMarketDataSource(directory);

        assertEquals(1, source.securities().count().block());
        assertEquals(1, source.dailyBars(LocalDate.of(2026, 7, 10)).count().block());
        assertEquals(2, source.dailyBars(LocalDate.of(2026, 7, 9), LocalDate.of(2026, 7, 10)).count().block());
        assertEquals("BAOSTOCK", source.sourceCode());
    }
}

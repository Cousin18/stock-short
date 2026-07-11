package com.example.stocks.crawler;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EastMoneyResponseParserTest {
    private static final String RESPONSE = """
            {"data":{"diff":[
              {"f12":"600000","f14":"浦发银行","f2":10.50,"f17":10.00,"f15":11.00,"f16":9.80,"f5":1000000,"f6":10500000,"f8":2.35,"f20":300000000000,"f21":250000000000},
              {"f12":"000001","f14":"平安银行","f2":12.80,"f17":12.00,"f15":13.00,"f16":11.50,"f5":2000000,"f6":25000000},
              {"f12":"300001","f14":"特锐德","f2":20,"f17":19,"f15":21,"f16":18,"f5":1,"f6":20},
              {"f12":"600001","f14":"退市样本","f2":"-","f17":"-","f15":"-","f16":"-","f5":"-","f6":"-"}
            ]}}
            """;

    @Test
    void parsesOnlyShanghaiAndShenzhenMainBoardQuotes() {
        var snapshot = new EastMoneyResponseParser().parse(RESPONSE, LocalDate.of(2026, 7, 10));

        assertEquals(2, snapshot.securities().size());
        assertEquals(2, snapshot.bars().size());
        assertEquals("600000", snapshot.securities().getFirst().symbol());
        assertEquals(10_500_000, snapshot.bars().getFirst().amount().longValueExact());
        assertEquals("2.35", snapshot.bars().getFirst().turnoverRate().toPlainString());
        assertEquals(250_000_000_000L, snapshot.bars().getFirst().circulatingMarketCap().longValueExact());
    }

    @Test
    void parsesHistoricalDailyKline() {
        var response = """
                {"data":{"code":"600000","klines":[
                  "2026-07-09,10.00,10.50,11.00,9.80,1000000,10500000,0,0,0,2.35"
                ]}}
                """;

        var bars = new EastMoneyResponseParser().parseKlines(response);

        assertEquals(1, bars.size());
        assertEquals(LocalDate.of(2026, 7, 9), bars.getFirst().tradeDate());
        assertEquals(600000, bars.getFirst().securityId());
        assertEquals(10_500_000, bars.getFirst().amount().longValueExact());
        assertEquals("2.35", bars.getFirst().turnoverRate().toPlainString());
    }
}

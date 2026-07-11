package com.example.stocks.crawler;

import com.example.stocks.domain.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;

final class EastMoneyResponseParser {
    private final ObjectMapper mapper = new ObjectMapper();

    EastMoneySnapshot parse(String json, LocalDate tradeDate) {
        try {
            var securities = new ArrayList<Security>();
            var bars = new ArrayList<DailyBar>();
            for (JsonNode quote : mapper.readTree(json).path("data").path("diff")) {
                var symbol = quote.path("f12").asText();
                var market = market(symbol);
                if (market == null || !numeric(quote, "f2", "f17", "f15", "f16", "f5", "f6")) continue;
                long id = Long.parseLong(symbol);
                var name = quote.path("f14").asText();
                securities.add(new Security(id, symbol, name, market, Board.MAIN,
                        name.contains("ST") || name.contains("退"), true, LocalDate.of(1990, 1, 1)));
                bars.add(new DailyBar(id, tradeDate, decimal(quote, "f17"), decimal(quote, "f15"),
                        decimal(quote, "f16"), decimal(quote, "f2"), quote.path("f5").asLong(),
                        decimal(quote, "f6"), "EASTMONEY", 1));
            }
            return new EastMoneySnapshot(securities, bars);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid EastMoney response", e);
        }
    }

    private static Market market(String symbol) {
        if (symbol.matches("60[0135]\\d{3}")) return Market.SSE;
        if (symbol.matches("00[0123]\\d{3}")) return Market.SZSE;
        return null;
    }

    private static boolean numeric(JsonNode node, String... fields) {
        for (var field : fields) if (!node.path(field).isNumber()) return false;
        return true;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        return node.path(field).decimalValue();
    }
}

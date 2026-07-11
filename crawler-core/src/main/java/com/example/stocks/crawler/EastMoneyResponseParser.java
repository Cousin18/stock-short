package com.example.stocks.crawler;

import com.example.stocks.domain.Board;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.Security;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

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
                        decimal(quote, "f6"), "EASTMONEY", 1, metric(quote, "f8", new BigDecimal("100")),
                        metric(quote, "f20", null), metric(quote, "f21", null)));
            }
            return new EastMoneySnapshot(securities, bars);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid EastMoney response", e);
        }
    }

    int total(String json) {
        try {
            return mapper.readTree(json).path("data").path("total").asInt();
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid EastMoney response", e);
        }
    }

    List<DailyBar> parseKlines(String json) {
        try {
            var data = mapper.readTree(json).path("data");
            long id = Long.parseLong(data.path("code").asText());
            var bars = new ArrayList<DailyBar>();
            for (var line : data.path("klines")) {
                var value = line.asText().split(",");
                bars.add(new DailyBar(id, LocalDate.parse(value[0]), new BigDecimal(value[1]),
                        new BigDecimal(value[3]), new BigDecimal(value[4]), new BigDecimal(value[2]),
                        Long.parseLong(value[5]), new BigDecimal(value[6]), "EASTMONEY", 1,
                        value.length > 10 ? metric(value[10], new BigDecimal("100")) : null, null, null));
            }
            return bars;
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid EastMoney kline response", e);
        }
    }

    private static Market market(String symbol) {
        if (symbol.matches("60[0135]\\d{3}")) return Market.SSE;
        if (symbol.matches("00[0123]\\d{3}")) return Market.SZSE;
        return null;
    }

    private static boolean numeric(JsonNode node, String... fields) {
        for (var field : fields) {
            if (!node.path(field).isNumber()) return false;
        }
        return true;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        return node.path(field).decimalValue();
    }

    private static BigDecimal metric(JsonNode node, String field, BigDecimal maximum) {
        return node.path(field).isNumber() ? metric(node.path(field).asText(), maximum) : null;
    }

    private static BigDecimal metric(String value, BigDecimal maximum) {
        try {
            var result = new BigDecimal(value);
            return result.signum() >= 0 && (maximum == null || result.compareTo(maximum) <= 0) ? result : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}

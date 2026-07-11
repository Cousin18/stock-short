package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.*;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

public final class CsvBootstrapMarketDataSource implements MarketDataSource {
    private final List<Security> securities;
    private final List<DailyBar> bars;
    private final String sourceCode;

    public CsvBootstrapMarketDataSource(Path directory) {
        try {
            securities = Files.readAllLines(directory.resolve("securities.csv")).stream().skip(1)
                    .filter(line -> !line.isBlank()).map(CsvBootstrapMarketDataSource::security).toList();
            bars = Files.readAllLines(directory.resolve("daily-bars.csv")).stream().skip(1)
                    .filter(line -> !line.isBlank()).map(CsvBootstrapMarketDataSource::bar).toList();
            sourceCode = bars.isEmpty() ? "CSV" : bars.getFirst().sourceCode();
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid BaoStock bootstrap directory: " + directory, e);
        }
    }

    @Override public String sourceCode() { return sourceCode; }
    @Override public Flux<Security> securities() { return Flux.fromIterable(securities); }
    @Override public Flux<DailyBar> dailyBars(LocalDate date) {
        return Flux.fromIterable(bars).filter(bar -> bar.tradeDate().equals(date));
    }
    @Override public Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
        return Flux.fromIterable(bars).filter(bar -> !bar.tradeDate().isBefore(from) && !bar.tradeDate().isAfter(to));
    }

    private static Security security(String line) {
        var v = line.split(",", -1);
        return new Security(Long.parseLong(v[0]), v[1], v[2], Market.valueOf(v[3]), Board.valueOf(v[4]),
                Boolean.parseBoolean(v[5]), Boolean.parseBoolean(v[6]), LocalDate.parse(v[7]));
    }

    private static DailyBar bar(String line) {
        var v = line.split(",", -1);
        return new DailyBar(Long.parseLong(v[0]), LocalDate.parse(v[1]), decimal(v[2]), decimal(v[3]),
                decimal(v[4]), decimal(v[5]), Long.parseLong(v[6]), decimal(v[7]), v[8], Integer.parseInt(v[9]));
    }

    private static BigDecimal decimal(String value) { return new BigDecimal(value); }
}

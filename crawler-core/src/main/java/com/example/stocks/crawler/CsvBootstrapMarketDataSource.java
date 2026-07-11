package com.example.stocks.crawler;

import com.example.stocks.data.MarketDataSource;
import com.example.stocks.domain.Board;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.stream.Stream;

public final class CsvBootstrapMarketDataSource implements MarketDataSource {
    private final Path securitiesFile;
    private final Path barsFile;
    private final String sourceCode;

    public CsvBootstrapMarketDataSource(Path directory) {
        securitiesFile = directory.resolve("securities.csv");
        barsFile = directory.resolve("daily-bars.csv");
        try (var lines = Files.lines(barsFile)) {
            sourceCode = lines.skip(1).filter(line -> !line.isBlank()).map(CsvBootstrapMarketDataSource::bar)
                    .map(DailyBar::sourceCode).findFirst().orElse("CSV");
            if (!Files.isRegularFile(securitiesFile)) {
                throw new IllegalArgumentException("securities.csv not found");
            }
        } catch (Exception error) {
            throw new IllegalArgumentException("invalid BaoStock bootstrap directory: " + directory, error);
        }
    }

    @Override
    public String sourceCode() { return sourceCode; }

    @Override
    public Flux<Security> securities() {
        return lines(securitiesFile).map(CsvBootstrapMarketDataSource::security);
    }

    @Override
    public Flux<DailyBar> dailyBars(LocalDate date) {
        return lines(barsFile).map(CsvBootstrapMarketDataSource::bar)
                .filter(bar -> bar.tradeDate().equals(date));
    }

    @Override
    public Flux<DailyBar> dailyBars(LocalDate from, LocalDate to) {
        return lines(barsFile).map(CsvBootstrapMarketDataSource::bar)
                .filter(bar -> !bar.tradeDate().isBefore(from) && !bar.tradeDate().isAfter(to));
    }

    private static Flux<String> lines(Path file) {
        return Flux.using(() -> open(file), stream -> Flux.fromStream(stream.skip(1))
                .filter(line -> !line.isBlank()), Stream::close);
    }

    private static Stream<String> open(Path file) {
        try {
            return Files.lines(file);
        } catch (IOException error) {
            throw new IllegalArgumentException("cannot read CSV: " + file, error);
        }
    }

    private static Security security(String line) {
        var value = line.split(",", -1);
        return new Security(Long.parseLong(value[0]), value[1], value[2], Market.valueOf(value[3]),
                Board.valueOf(value[4]), Boolean.parseBoolean(value[5]), Boolean.parseBoolean(value[6]),
                LocalDate.parse(value[7]));
    }

    private static DailyBar bar(String line) {
        var value = line.split(",", -1);
        return new DailyBar(Long.parseLong(value[0]), LocalDate.parse(value[1]), decimal(value[2]), decimal(value[3]),
                decimal(value[4]), decimal(value[5]), Long.parseLong(value[6]), decimal(value[7]), value[8],
                Integer.parseInt(value[9]));
    }

    private static BigDecimal decimal(String value) { return new BigDecimal(value); }
}

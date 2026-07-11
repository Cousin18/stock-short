package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import com.example.stocks.crawler.CsvBootstrapMarketDataSource;
import com.example.stocks.crawler.EastMoneyMarketDataSource;
import com.example.stocks.crawler.FailingMarketDataSource;
import com.example.stocks.crawler.MockMarketDataSource;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.storage.MySqlStorageConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.LocalDate;
import java.time.Duration;
import java.time.ZoneId;
import java.nio.file.Path;
import java.util.List;

@SpringBootApplication
@Import(MySqlStorageConfiguration.class)
@EnableScheduling
public class CrawlerApplication {
    public static void main(String[] args) { SpringApplication.run(CrawlerApplication.class, args); }

    @Bean
    WebClient.Builder webClientBuilder() { return WebClient.builder(); }

    @Bean
    CrawlerPipeline crawlerPipeline(MarketDataRepository repository, WebClient.Builder webClient,
                                    @Value("${crawler.eastmoney.enabled:true}") boolean eastMoneyEnabled,
                                    @Value("${crawler.eastmoney.base-url:https://82.push2.eastmoney.com}") String baseUrl,
                                    @Value("${crawler.eastmoney.history-base-url:https://push2his.eastmoney.com}") String historyBaseUrl,
                                    @Value("${crawler.eastmoney.history-concurrency:4}") int historyConcurrency,
                                    @Value("${crawler.eastmoney.request-interval-ms:250}") long requestIntervalMs,
                                    @Value("${crawler.baostock-bootstrap-dir:}") String bootstrapDir) {
        if (!bootstrapDir.isBlank()) {
            return new CrawlerPipeline(List.of(new CsvBootstrapMarketDataSource(Path.of(bootstrapDir))), repository, .98);
        }
        if (eastMoneyEnabled) {
            var source = new EastMoneyMarketDataSource(webClient.baseUrl(baseUrl).build(),
                    webClient.clone().baseUrl(historyBaseUrl).build(),
                    LocalDate.now(ZoneId.of("Asia/Shanghai")), historyConcurrency,
                    Duration.ofMillis(requestIntervalMs));
            return new CrawlerPipeline(List.of(source), repository, .98);
        }
        return new CrawlerPipeline(List.of(new FailingMarketDataSource("MOCK_A"),
                new MockMarketDataSource("MOCK_B", false)), repository, .98);
    }
}

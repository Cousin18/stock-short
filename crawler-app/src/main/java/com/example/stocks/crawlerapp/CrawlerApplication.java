package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import com.example.stocks.crawler.FailingMarketDataSource;
import com.example.stocks.crawler.MockMarketDataSource;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.storage.MySqlStorageConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.List;

@SpringBootApplication
@Import(MySqlStorageConfiguration.class)
@EnableScheduling
public class CrawlerApplication {
    public static void main(String[] args) { SpringApplication.run(CrawlerApplication.class, args); }

    @Bean
    CrawlerPipeline crawlerPipeline(MarketDataRepository repository) {
        return new CrawlerPipeline(List.of(new FailingMarketDataSource("MOCK_A"),
                new MockMarketDataSource("MOCK_B", false)), repository, .98);
    }
}

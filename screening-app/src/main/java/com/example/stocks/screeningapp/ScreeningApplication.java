package com.example.stocks.screeningapp;

import com.example.stocks.analysis.AfterCloseAnalysisService;
import com.example.stocks.analysis.AnalysisConfig;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.storage.MySqlStorageConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import(MySqlStorageConfiguration.class)
public class ScreeningApplication {
    public static void main(String[] args) { SpringApplication.run(ScreeningApplication.class, args); }

    @Bean
    AfterCloseAnalysisService analysisService(MarketDataRepository repository,
            @Value("${analysis.history-bars:300}") int historyBars,
            @Value("${analysis.top-n:50}") int topN,
            @Value("${analysis.parallelism:8}") int parallelism,
            @Value("${analysis.minimum-average-amount:50000000}") double minimumAverageAmount) {
        return new AfterCloseAnalysisService(repository,
                new AnalysisConfig(historyBars, topN, parallelism, minimumAverageAmount));
    }
}

package com.example.stocks.screeningapp;

import com.example.stocks.analysis.AfterCloseAnalysisService;
import com.example.stocks.analysis.AnalysisConfig;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.storage.MySqlStorageConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import(MySqlStorageConfiguration.class)
public class ScreeningApplication {
    public static void main(String[] args) { SpringApplication.run(ScreeningApplication.class, args); }

    @Bean
    AfterCloseAnalysisService analysisService(MarketDataRepository repository) {
        return new AfterCloseAnalysisService(repository, new AnalysisConfig(300, 50,
                Math.max(2, Runtime.getRuntime().availableProcessors()), 50_000_000));
    }
}

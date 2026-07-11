package com.example.stocks.storage;

import com.example.stocks.data.MarketDataRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.r2dbc.core.DatabaseClient;

@Configuration
public class MySqlStorageConfiguration {
    @Bean
    MarketDataRepository marketDataRepository(DatabaseClient client) {
        return new MySqlMarketRepository(client);
    }
}

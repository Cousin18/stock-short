package com.example.stocks.storage;

import com.example.stocks.data.MarketDataRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;

@Configuration
public class MySqlStorageConfiguration {
    @Bean
    TransactionalOperator transactionalOperator(ReactiveTransactionManager transactionManager) {
        return TransactionalOperator.create(transactionManager);
    }

    @Bean
    MarketDataRepository marketDataRepository(DatabaseClient client, TransactionalOperator transactions) {
        return new MySqlMarketRepository(client, transactions);
    }
}

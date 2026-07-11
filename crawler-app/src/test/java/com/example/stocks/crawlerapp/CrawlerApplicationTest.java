package com.example.stocks.crawlerapp;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CrawlerApplicationTest {
    @Test
    void providesWebClientBuilderForMarketDataSources() {
        assertNotNull(new CrawlerApplication().webClientBuilder());
        assertNotNull(new CrawlerApplication().webClientBuilder().build());
    }
}

package com.example.stocks.crawlerapp;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrawlerApplicationTest {
    @Test
    void providesWebClientBuilderForMarketDataSources() {
        assertNotNull(new CrawlerApplication().webClientBuilder());
        assertNotNull(new CrawlerApplication().webClientBuilder().build());
    }

    @Test
    void configuresAnExplicitTrustedProxy() {
        assertTrue(CrawlerApplication.jdkHttpClient("127.0.0.1", 7890, "", "").proxy().isPresent());
    }
}

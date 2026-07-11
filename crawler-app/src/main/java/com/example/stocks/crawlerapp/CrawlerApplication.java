package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import com.example.stocks.crawler.CsvBootstrapMarketDataSource;
import com.example.stocks.crawler.EastMoneyMarketDataSource;
import com.example.stocks.crawler.FailingMarketDataSource;
import com.example.stocks.crawler.MockMarketDataSource;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.Market;
import com.example.stocks.storage.MySqlStorageConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.LocalDate;
import java.time.Duration;
import java.time.ZoneId;
import java.nio.file.Path;
import java.net.http.HttpClient;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.ProxySelector;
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
                                    @Value("${crawler.eastmoney.base-url:https://push2.eastmoney.com}") String baseUrl,
                                    @Value("${crawler.eastmoney.history-base-url:https://push2his.eastmoney.com}") String historyBaseUrl,
                                    @Value("${crawler.eastmoney.history-concurrency:2}") int historyConcurrency,
                                    @Value("${crawler.eastmoney.request-interval-ms:800}") long requestIntervalMs,
                                    @Value("${crawler.eastmoney.cookie:}") String eastMoneyCookie,
                                    @Value("${crawler.eastmoney.proxy.host:}") String proxyHost,
                                    @Value("${crawler.eastmoney.proxy.port:0}") int proxyPort,
                                    @Value("${crawler.eastmoney.proxy.username:}") String proxyUsername,
                                    @Value("${crawler.eastmoney.proxy.password:}") String proxyPassword,
                                    @Value("${crawler.baostock-bootstrap-dir:}") String bootstrapDir) {
        if (!bootstrapDir.isBlank()) {
            return new CrawlerPipeline(List.of(new CsvBootstrapMarketDataSource(Path.of(bootstrapDir))), repository, .98);
        }
        if (eastMoneyEnabled) {
            var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
            var snapshotDate = repository.findTradingDaysEndingAt(Market.SSE, today, 1).next()
                    .blockOptional().orElseThrow(() -> new IllegalStateException(
                            "trading calendar is incomplete: " + today));
            var connector = new JdkClientHttpConnector(jdkHttpClient(proxyHost, proxyPort, proxyUsername, proxyPassword));
            var snapshotClient = eastMoneyClient(webClient.clone().clientConnector(connector), baseUrl, eastMoneyCookie);
            var historyClient = eastMoneyClient(webClient.clone().clientConnector(connector), historyBaseUrl, eastMoneyCookie);
            var source = new EastMoneyMarketDataSource(snapshotClient, historyClient,
                    snapshotDate, historyConcurrency,
                    Duration.ofMillis(requestIntervalMs), repository.findTargetSecurities());
            return new CrawlerPipeline(List.of(source), repository, .98);
        }
        return new CrawlerPipeline(List.of(new FailingMarketDataSource("MOCK_A"),
                new MockMarketDataSource("MOCK_B", false)), repository, .98);
    }

    private static WebClient eastMoneyClient(WebClient.Builder webClient, String baseUrl, String cookie) {
        var builder = webClient.clone().baseUrl(baseUrl)
                .defaultHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36 Edg/150.0.0.0")
                .defaultHeader("Referer", "https://quote.eastmoney.com/")
                .defaultHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .defaultHeader("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .defaultHeader("Cache-Control", "no-cache")
                .defaultHeader("Pragma", "no-cache");
        if (!cookie.isBlank()) builder.defaultHeader("Cookie", cookie);
        return builder.build();
    }

    static HttpClient jdkHttpClient(String proxyHost, int proxyPort, String proxyUsername, String proxyPassword) {
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if (proxyHost.isBlank()) return builder.build();
        if (proxyPort < 1 || proxyPort > 65535) throw new IllegalArgumentException("proxy port must be 1..65535");
        builder.proxy(ProxySelector.of(new InetSocketAddress(proxyHost, proxyPort)));
        if (!proxyUsername.isBlank()) {
            builder.authenticator(new Authenticator() {
                @Override protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(proxyUsername, proxyPassword.toCharArray());
                }
            });
        }
        return builder.build();
    }
}

package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.Market;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.ZoneId;

@Component
@ConditionalOnProperty(name = "crawler.schedule.enabled", havingValue = "true")
final class AfterCloseScheduler {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private final CrawlerPipeline pipeline;
    private final MarketDataRepository repository;
    private final int maximumBackfillDays;
    AfterCloseScheduler(CrawlerPipeline pipeline, MarketDataRepository repository,
                        @Value("${crawler.schedule.maximum-backfill-days:30}") int maximumBackfillDays) {
        this.pipeline = pipeline;
        this.repository = repository;
        this.maximumBackfillDays = maximumBackfillDays;
    }

    @Scheduled(cron = "${crawler.schedule.cron:0 30 16 * * MON-FRI}", zone = "Asia/Shanghai")
    Mono<Void> collectAfterClose() {
        var date = LocalDate.now(SHANGHAI);
        return repository.isTradingDay(Market.SSE, date).filter(Boolean::booleanValue).flatMap(ignored ->
                repository.findLatestPublishedTradeDate().defaultIfEmpty(date.minusDays(1))).flatMap(last -> {
            if (!last.isBefore(date)) return Mono.empty();
            return repository.findTradingDays(Market.SSE, backfillStart(last, date, maximumBackfillDays), date)
                    .takeLast(maximumBackfillDays).concatMap(pipeline::collect).then();
        });
    }

    static LocalDate backfillStart(LocalDate latest, LocalDate target, int maximumDays) {
        var missingStart = latest.plusDays(1);
        var cappedStart = target.minusDays(maximumDays - 1L);
        return missingStart.isBefore(cappedStart) ? cappedStart : missingStart;
    }
}

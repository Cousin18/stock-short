package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;

@Component
@ConditionalOnProperty(name = "crawler.schedule.enabled", havingValue = "true")
final class AfterCloseScheduler {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private final CrawlerPipeline pipeline;
    AfterCloseScheduler(CrawlerPipeline pipeline) { this.pipeline = pipeline; }

    @Scheduled(cron = "${crawler.schedule.cron:0 30 16 * * MON-FRI}", zone = "Asia/Shanghai")
    Mono<Void> collectAfterClose() {
        var date = LocalDate.now(SHANGHAI);
        if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) return Mono.empty();
        // ponytail: weekday fallback; replace with the exchange calendar adapter when a real source is selected.
        return pipeline.collect(date).then();
    }
}

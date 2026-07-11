package com.example.stocks.crawlerapp;

import com.example.stocks.crawler.CrawlerPipeline;
import com.example.stocks.domain.DatasetBatch;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.CrossOrigin;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.time.DayOfWeek;
import java.time.LocalDate;

@RestController
@CrossOrigin(origins = "${app.dashboard-origin:http://localhost:8080}")
public final class CrawlerController {
    private final CrawlerPipeline pipeline;
    public CrawlerController(CrawlerPipeline pipeline) { this.pipeline = pipeline; }

    @PostMapping("/api/crawler/jobs")
    Mono<CrawlerJobResponse> collect(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tradeDate,
                                     @RequestParam(defaultValue = "1") int historyDays) {
        if (historyDays < 1 || historyDays > 800) return Mono.error(new IllegalArgumentException("historyDays must be 1..800"));
        var start = tradeDate.minusDays(historyDays - 1L);
        return Flux.range(0, historyDays).map(start::plusDays)
                .filter(date -> date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY)
                .concatMap(pipeline::collect).last().map(CrawlerJobResponse::from);
    }

    record CrawlerJobResponse(String datasetVersion, LocalDate tradeDate, String status, int expectedCount, int actualCount) {
        static CrawlerJobResponse from(DatasetBatch b) {
            return new CrawlerJobResponse(b.version(), b.tradeDate(), b.status().name(), b.expectedCount(), b.actualCount());
        }
    }
}

package com.example.stocks.crawlerapp;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@CrossOrigin(origins = "${app.dashboard-origin:http://localhost:8080}")
public final class BaoStockController {
    private final BaoStockJobService service;

    BaoStockController(BaoStockJobService service) { this.service = service; }

    @PostMapping("/api/crawler/baostock/jobs")
    BaoStockJobService.JobStatus start(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return service.start(startDate, endDate);
    }

    @GetMapping("/api/crawler/baostock/jobs/status")
    BaoStockJobService.JobStatus status() { return service.status(); }
}

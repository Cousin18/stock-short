package com.example.stocks.crawlerapp;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AfterCloseSchedulerTest {
    @Test
    void resumesFromDayAfterLatestPublishedBatch() {
        assertEquals(LocalDate.of(2026, 7, 8), AfterCloseScheduler.backfillStart(
                LocalDate.of(2026, 7, 7), LocalDate.of(2026, 7, 10), 30));
    }

    @Test
    void capsAutomaticCatchUpWindow() {
        assertEquals(LocalDate.of(2026, 6, 11), AfterCloseScheduler.backfillStart(
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 7, 10), 30));
    }
}

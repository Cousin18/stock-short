package com.example.stocks.storage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationSchemaTest {
    @Test
    void migrationContainsIdempotencyAndTraceabilityConstraints() throws IOException {
        try (var input = getClass().getResourceAsStream("/db/migration/V1__init.sql")) {
            var sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sql.contains("UNIQUE KEY uk_daily_bar"));
            assertTrue(sql.contains("UNIQUE KEY uk_analysis_run"));
            assertTrue(sql.contains("UNIQUE KEY uk_screening_result"));
            assertTrue(sql.contains("dataset_version"));
        }
    }

    @Test
    void riskMetricsMigrationAddsTurnoverAndMarketCaps() throws IOException {
        try (var input = getClass().getResourceAsStream("/db/migration/V2__daily_risk_metrics.sql")) {
            var sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sql.contains("turnover_rate"));
            assertTrue(sql.contains("total_market_cap"));
            assertTrue(sql.contains("circulating_market_cap"));
        }
    }

    @Test
    void datasetMigrationCreatesExplicitBarMembership() throws IOException {
        try (var input = getClass().getResourceAsStream("/db/migration/V4__dataset_bar_membership.sql")) {
            var sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sql.contains("CREATE TABLE dataset_bar"));
            assertTrue(sql.contains("dataset_batch_id"));
            assertTrue(sql.contains("market_daily_bar_id"));
            assertTrue(sql.contains("published_at"));
        }
    }

    @Test
    void pointInTimeMigrationAddsPriceAndHistoricalState() throws IOException {
        try (var input = getClass().getResourceAsStream("/db/migration/V5__point_in_time_market_state.sql")) {
            var sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sql.contains("price_mode"));
            assertTrue(sql.contains("delisted"));
            assertTrue(sql.contains("adjustment_factor"));
            assertTrue(sql.contains("created_at"));
        }
    }
}

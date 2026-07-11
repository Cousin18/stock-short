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
}

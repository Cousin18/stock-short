package com.example.stocks.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HistoryCoverageTest {
    @Test
    void comparesDatabaseCountsWithoutBooleanConversion() {
        assertTrue(MySqlMarketRepository.sufficientHistory(100L, 98L, .98));
        assertFalse(MySqlMarketRepository.sufficientHistory(100L, 97L, .98));
        assertFalse(MySqlMarketRepository.sufficientHistory(0L, 0L, .98));
    }

    @Test
    void convertsMysqlNumericBoolean() {
        assertTrue(MySqlMarketRepository.databaseBoolean((byte) 1));
        assertFalse(MySqlMarketRepository.databaseBoolean((byte) 0));
    }
}

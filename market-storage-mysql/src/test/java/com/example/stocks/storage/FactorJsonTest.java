package com.example.stocks.storage;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactorJsonTest {
    @Test
    void roundTripsFactorsWithHutool() {
        var factors = new LinkedHashMap<String, Double>();
        factors.put("trend", 0.12D);
        factors.put("volume", 1.5D);
        assertEquals(factors, MySqlMarketRepository.readFactors(
                MySqlMarketRepository.writeFactors(factors), 7L));
    }

    @Test
    void rejectsMalformedJsonWithRunContext() {
        var error = assertThrows(IllegalStateException.class,
                () -> MySqlMarketRepository.readFactors("not-json", 7L));
        assertTrue(error.getMessage().contains("runId=7"));
    }

    @Test
    void rejectsNonFiniteFactorBeforeSerialization() {
        assertThrows(IllegalArgumentException.class,
                () -> MySqlMarketRepository.writeFactors(Map.of("trend", Double.NaN)));
    }
}

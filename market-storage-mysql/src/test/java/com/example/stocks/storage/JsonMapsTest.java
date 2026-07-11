package com.example.stocks.storage;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonMapsTest {
    @Test
    void roundTripsControlledFactorMap() {
        var factors = Map.of("trend", .12, "volume", 1.5);
        assertEquals(factors, JsonMaps.read(JsonMaps.write(factors)));
    }
}

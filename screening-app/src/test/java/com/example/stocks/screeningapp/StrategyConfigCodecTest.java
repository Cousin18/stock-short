package com.example.stocks.screeningapp;

import com.example.stocks.analysis.AnalysisConfig;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class StrategyConfigCodecTest {
    @Test
    void hashIsStableAndChangesWithEffectiveConfiguration() {
        var codec = new StrategyConfigCodec();
        var config = new AnalysisConfig(80, 10, 2, 100_000D);
        var first = codec.snapshot(config, new BigDecimal("30.00"));
        var same = codec.snapshot(config, new BigDecimal("30.0"));
        var changed = codec.snapshot(new AnalysisConfig(80, 20, 2, 100_000D), new BigDecimal("30"));

        assertEquals(codec.hash(first), codec.hash(same));
        assertNotEquals(codec.hash(first), codec.hash(changed));
        assertEquals(64, codec.hash(first).length());
    }
}

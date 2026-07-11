package com.example.stocks.screeningapp;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class StaticPageTest {
    @Test
    void dashboardContainsAllOperationalViews() throws Exception {
        try (var input = getClass().getResourceAsStream("/static/index.html")) {
            var html = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(html.contains("数据采集"));
            assertTrue(html.contains("数据质量"));
            assertTrue(html.contains("观察池"));
            assertTrue(html.contains("策略回测"));
        }
    }
}

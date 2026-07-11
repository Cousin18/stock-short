package com.example.stocks.ta4j;

import java.util.Map;

public record ScreeningSignal(boolean candidate, Map<String, Double> factors, String reasons) {}

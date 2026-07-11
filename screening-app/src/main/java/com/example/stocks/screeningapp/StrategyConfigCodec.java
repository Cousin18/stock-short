package com.example.stocks.screeningapp;

import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.json.JSONUtil;
import com.example.stocks.analysis.AnalysisConfig;

import java.math.BigDecimal;
import java.util.TreeMap;

final class StrategyConfigCodec {
    private static final String STRATEGY_VERSION = "short-term-v1";

    String snapshot(AnalysisConfig config, BigDecimal maximumPrice) {
        var values = new TreeMap<String, Object>();
        values.put("historyBars", config.historyBars());
        values.put("minimumAverageAmount", BigDecimal.valueOf(config.minimumAverageAmount()).toPlainString());
        values.put("parallelism", config.parallelism());
        values.put("strategyVersion", STRATEGY_VERSION);
        values.put("topN", config.topN());
        values.put("maximumPrice", maximumPrice == null ? null : maximumPrice.stripTrailingZeros().toPlainString());
        return JSONUtil.toJsonStr(values);
    }

    String hash(String snapshot) {
        return DigestUtil.sha256Hex(snapshot);
    }
}

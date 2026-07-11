package com.example.stocks.storage;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

final class JsonMaps {
    private JsonMaps() {}

    static String write(Map<String, Double> values) {
        return values.entrySet().stream().map(e -> {
                    if (!e.getKey().matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("invalid factor code");
                    return "\"" + e.getKey() + "\":" + e.getValue();
                })
                .collect(Collectors.joining(",", "{", "}"));
    }

    static Map<String, Double> read(String json) {
        var result = new LinkedHashMap<String, Double>();
        var body = json == null ? "" : json.trim();
        if (body.equals("{}") || body.isEmpty()) return result;
        if (!body.startsWith("{") || !body.endsWith("}")) throw new IllegalArgumentException("invalid factors json");
        for (var item : body.substring(1, body.length() - 1).split(",")) {
            var pair = item.split(":", 2);
            var key = pair[0].trim().replaceAll("^\"|\"$", "");
            if (!key.matches("[A-Za-z0-9_-]+") || pair.length != 2) throw new IllegalArgumentException("invalid factors json");
            result.put(key, Double.parseDouble(pair[1]));
        }
        return result;
    }
}

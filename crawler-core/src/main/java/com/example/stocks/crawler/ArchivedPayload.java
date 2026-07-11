package com.example.stocks.crawler;

import java.nio.file.Path;

public record ArchivedPayload(Path path, String sha256, long bytes) {}

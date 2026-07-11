package com.example.stocks.crawler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class GzipRawArchive {
    private final Path root;
    public GzipRawArchive(Path root) { this.root = root.toAbsolutePath().normalize(); }

    public ArchivedPayload store(String source, String dataType, String batch, byte[] payload) throws IOException {
        var hash = sha256(payload);
        var date = LocalDate.now();
        var directory = root.resolve(safe(source)).resolve(safe(dataType)).resolve(Integer.toString(date.getYear()))
                .resolve(String.format("%02d", date.getMonthValue())).resolve(String.format("%02d", date.getDayOfMonth()))
                .resolve(safe(batch)).normalize();
        if (!directory.startsWith(root)) throw new IllegalArgumentException("archive path escapes root");
        Files.createDirectories(directory);
        var path = directory.resolve(hash + ".gz");
        try (var output = new GZIPOutputStream(Files.newOutputStream(path))) { output.write(payload); }
        return new ArchivedPayload(path, hash, payload.length);
    }

    public byte[] read(Path path) throws IOException {
        var resolved = path.toAbsolutePath().normalize();
        if (!resolved.startsWith(root)) throw new IllegalArgumentException("archive path escapes root");
        try (var input = new GZIPInputStream(Files.newInputStream(resolved))) { return input.readAllBytes(); }
    }

    private static String safe(String value) {
        if (value == null || !value.matches("[A-Za-z0-9._-]+")) throw new IllegalArgumentException("unsafe archive segment");
        return value;
    }

    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}

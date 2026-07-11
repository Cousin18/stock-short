package com.example.stocks.crawler;

public final class HttpStatusException extends RuntimeException {
    private final int status;
    public HttpStatusException(int status, String message) { super(message); this.status = status; }
    public int status() { return status; }
}

package com.example.stocks.screeningapp;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebExchange;

import java.time.Instant;

@RestControllerAdvice
final class ApiErrorHandler {
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ApiError handle(RuntimeException error, ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(error instanceof IllegalArgumentException ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT);
        return new ApiError(error instanceof IllegalArgumentException ? "INVALID_REQUEST" : "INVALID_STATE",
                error.getMessage(), exchange.getRequest().getId(), Instant.now());
    }

    record ApiError(String code, String message, String requestId, Instant timestamp) {}
}

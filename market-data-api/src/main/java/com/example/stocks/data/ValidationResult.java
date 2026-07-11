package com.example.stocks.data;

import java.util.List;

public record ValidationResult(boolean valid, List<String> errors) {
    public static ValidationResult ok() { return new ValidationResult(true, List.of()); }
    public static ValidationResult failed(String error) { return new ValidationResult(false, List.of(error)); }
}

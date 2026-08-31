package com.example.finqa.external;

public record CompanySymbolMatch(
        String company,
        String symbol,
        String exchange,
        String provider,
        String status,
        double confidence,
        String message) {

    public boolean resolved() {
        return "resolved".equals(status);
    }
}

package com.example.finqa.external;

public record MarketQuote(
        String symbol,
        Double price,
        String currency,
        String source,
        String asOf,
        String freshness,
        String status,
        String message) {
}

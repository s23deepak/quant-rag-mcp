package com.example.finqa.external;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

public class StooqMarketDataProvider implements MarketDataProvider {

    private static final String DEFAULT_BASE_URL = "https://stooq.com";

    private final RestClient restClient;

    @Autowired
    public StooqMarketDataProvider(RestClient.Builder restClientBuilder, Environment environment) {
        this(restClientBuilder.baseUrl(environment.getProperty("market-data.stooq.base-url", DEFAULT_BASE_URL)).build());
    }

    StooqMarketDataProvider(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public MarketQuote latestQuote(String symbol) {
        String normalizedSymbol = normalizeSymbol(symbol);
        if (normalizedSymbol.isBlank()) {
            return unavailable("", "A ticker symbol is required.");
        }

        String stooqSymbol = normalizedSymbol.contains(".")
                ? normalizedSymbol.toLowerCase(Locale.ROOT)
                : normalizedSymbol.toLowerCase(Locale.ROOT) + ".us";

        String csv = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/q/l/")
                        .queryParam("s", stooqSymbol)
                        .queryParam("f", "sd2t2ohlcv")
                        .queryParam("h")
                        .queryParam("e", "csv")
                        .build())
                .retrieve()
                .body(String.class);

        return parseStooqCsv(normalizedSymbol, csv);
    }

    static MarketQuote parseStooqCsv(String requestedSymbol, String csv) {
        if (csv == null || csv.isBlank()) {
            return unavailable(requestedSymbol, "The market data provider returned an empty response.");
        }

        String[] lines = csv.strip().split("\\R");
        String[] fields = Arrays.stream(lines[lines.length - 1].split(",", -1))
                .map(String::trim)
                .toArray(String[]::new);
        if (fields.length < 7 || containsNoData(fields)) {
            return unavailable(requestedSymbol, "No quote was available for " + requestedSymbol + ".");
        }

        Double close = parseDouble(fields[6]);
        if (close == null) {
            return unavailable(requestedSymbol, "No latest trade price was available for " + requestedSymbol + ".");
        }

        String asOf = parseAsOf(fields[1], fields[2]);
        return new MarketQuote(
                requestedSymbol,
                close,
                "USD",
                "Stooq",
                asOf,
                "latest available; may be delayed",
                "ok",
                "Quote retrieved from Stooq CSV endpoint.");
    }

    private static boolean containsNoData(String[] fields) {
        return Arrays.stream(fields).anyMatch(field -> "N/D".equalsIgnoreCase(field));
    }

    private static String parseAsOf(String date, String time) {
        try {
            LocalDate parsedDate = LocalDate.parse(date);
            LocalTime parsedTime = LocalTime.parse(time);
            return parsedDate + "T" + parsedTime;
        } catch (RuntimeException ex) {
            return date + " " + time;
        }
    }

    private static Double parseDouble(String value) {
        try {
            return Double.parseDouble(value);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String normalizeSymbol(String symbol) {
        if (symbol == null) {
            return "";
        }
        return symbol.trim()
                .replaceAll("[^A-Za-z0-9.]", "")
                .toUpperCase(Locale.ROOT);
    }

    private static MarketQuote unavailable(String symbol, String message) {
        return new MarketQuote(
                symbol,
                null,
                "USD",
                "Stooq",
                null,
                "unavailable",
                "unavailable",
                message);
    }
}

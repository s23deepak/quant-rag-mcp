package com.example.finqa.external;

import java.time.Instant;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class YahooMarketDataProvider implements MarketDataProvider {

    private static final String DEFAULT_BASE_URL = "https://query1.finance.yahoo.com";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public YahooMarketDataProvider(
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            Environment environment) {
        this(
                restClientBuilder.baseUrl(
                        environment.getProperty("market-data.yahoo.base-url", DEFAULT_BASE_URL)).build(),
                objectMapper);
    }

    YahooMarketDataProvider(RestClient restClient, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public MarketQuote latestQuote(String symbol) {
        String normalizedSymbol = normalizeSymbol(symbol);
        if (normalizedSymbol.isBlank()) {
            return unavailable("", "A ticker symbol is required.");
        }

        String body = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/v8/finance/chart/{symbol}")
                        .queryParam("range", "1d")
                        .queryParam("interval", "1m")
                        .build(normalizedSymbol))
                .retrieve()
                .body(String.class);

        return parseYahooChartResponse(normalizedSymbol, body);
    }

    static MarketQuote parseYahooChartResponse(String requestedSymbol, String body) {
        if (body == null || body.isBlank()) {
            return unavailable(requestedSymbol, "The market data provider returned an empty response.");
        }
        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode result = mapper.readTree(body).path("chart").path("result").path(0);
            if (result.isMissingNode() || result.isNull()) {
                return unavailable(requestedSymbol, "No quote was available for " + requestedSymbol + ".");
            }
            JsonNode meta = result.path("meta");
            Double price = doubleOrNull(meta.path("regularMarketPrice"));
            if (price == null) {
                price = latestClose(result.path("indicators").path("quote").path(0).path("close"));
            }
            if (price == null) {
                return unavailable(requestedSymbol, "No latest trade price was available for " + requestedSymbol + ".");
            }

            Long marketTime = longOrNull(meta.path("regularMarketTime"));
            String asOf = marketTime == null ? null : Instant.ofEpochSecond(marketTime).toString();
            return new MarketQuote(
                    textOrDefault(meta.path("symbol"), requestedSymbol),
                    price,
                    textOrDefault(meta.path("currency"), "USD"),
                    "Yahoo Finance",
                    asOf,
                    "latest available; may be delayed",
                    "ok",
                    "Quote retrieved from Yahoo Finance chart endpoint.");
        } catch (RuntimeException | java.io.IOException ex) {
            return unavailable(requestedSymbol, "Failed to parse market data response for " + requestedSymbol + ".");
        }
    }

    private static Double latestClose(JsonNode closes) {
        if (!closes.isArray()) {
            return null;
        }
        for (int i = closes.size() - 1; i >= 0; i--) {
            Double value = doubleOrNull(closes.path(i));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static Double doubleOrNull(JsonNode node) {
        return node.isNumber() ? node.asDouble() : null;
    }

    private static Long longOrNull(JsonNode node) {
        return node.isIntegralNumber() ? node.asLong() : null;
    }

    private static String textOrDefault(JsonNode node, String defaultValue) {
        return node.isTextual() ? node.asText() : defaultValue;
    }

    private static String normalizeSymbol(String symbol) {
        if (symbol == null) {
            return "";
        }
        return symbol.trim()
                .replaceAll("[^A-Za-z0-9.\\-]", "")
                .toUpperCase(Locale.ROOT);
    }

    private static MarketQuote unavailable(String symbol, String message) {
        return new MarketQuote(
                symbol,
                null,
                "USD",
                "Yahoo Finance",
                null,
                "unavailable",
                "unavailable",
                message);
    }
}

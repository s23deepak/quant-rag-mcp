package com.example.finqa.external;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;

@Service
public class FmpFinancialStatementProvider implements FinancialStatementProvider {

    private static final String DEFAULT_BASE_URL = "https://financialmodelingprep.com/stable";
    private static final String PROVIDER = "FMP";
    private static final Pattern EXPLICIT_SEARCH_SYMBOL = Pattern.compile("^[A-Z0-9]{1,6}(?:[.-][A-Z0-9]{1,4})?$");

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final String apiKey;

    @Autowired
    public FmpFinancialStatementProvider(
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            Environment environment) {
        this(restClientBuilder
                        .baseUrl(environment.getProperty("fundamentals.fmp.base-url", DEFAULT_BASE_URL))
                        .requestFactory(requestFactory(environment))
                        .build(),
                objectMapper,
                meterRegistry,
                environment.getProperty("fundamentals.fmp.api-key", ""));
    }

    FmpFinancialStatementProvider(
            RestClient restClient,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            String apiKey) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    @Override
    public String name() {
        return PROVIDER;
    }

    @Override
    public List<CompanySymbolMatch> searchSymbols(String query) {
        String normalizedQuery = query == null ? "" : query.trim();
        if (normalizedQuery.isBlank() || apiKey.isBlank()) {
            return List.of();
        }

        Timer.Sample sample = Timer.start(meterRegistry);
        String statusTag = "provider_error";
        try {
            String path = EXPLICIT_SEARCH_SYMBOL.matcher(normalizedQuery).matches()
                    ? "/search-symbol"
                    : "/search-name";
            List<CompanySymbolMatch> matches = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path(path)
                            .queryParam("query", normalizedQuery)
                            .queryParam("limit", 5)
                            .queryParam("apikey", apiKey)
                            .build())
                    .exchange((requestSpec, response) -> parseSymbolSearchResponse(
                            normalizedQuery,
                            response.getStatusCode(),
                            StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8)));
            statusTag = matches.isEmpty() ? "empty" : "ok";
            return matches;
        } catch (RuntimeException ex) {
            return List.of();
        } finally {
            meterRegistry.counter("fundamentals.provider.calls",
                    "provider", PROVIDER, "endpoint", "symbol-search", "status", statusTag).increment();
            sample.stop(meterRegistry.timer("fundamentals.provider.duration",
                    "provider", PROVIDER, "endpoint", "symbol-search", "status", statusTag));
        }
    }

    @Override
    public FinancialStatementResult incomeStatements(FinancialStatementRequest request) {
        FinancialStatementRequest normalizedRequest = request == null
                ? FinancialStatementRequest.annualIncomeStatement("", "", null, null)
                : request;
        if (normalizedRequest.symbol().isBlank()) {
            return FinancialStatementResult.unavailable(PROVIDER, "missing_symbol",
                    "A ticker symbol is required.", normalizedRequest);
        }
        if (apiKey.isBlank()) {
            return FinancialStatementResult.disabled(PROVIDER,
                    "FMP fundamentals are disabled because FMP_API_KEY is not configured.", normalizedRequest);
        }

        Timer.Sample sample = Timer.start(meterRegistry);
        String statusTag = "provider_error";
        try {
            int limit = rowLimit(normalizedRequest);
            FinancialStatementResult result = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/income-statement")
                            .queryParam("symbol", normalizedRequest.symbol())
                            .queryParam("period", "annual")
                            .queryParam("limit", limit)
                            .queryParam("apikey", apiKey)
                            .build())
                    .exchange((requestSpec, response) -> parseHttpResponse(
                            normalizedRequest,
                            response.getStatusCode(),
                            StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8)));
            statusTag = result.status();
            return result;
        } catch (RuntimeException ex) {
            return FinancialStatementResult.unavailable(PROVIDER, "provider_error",
                    "FMP income statement lookup failed for " + normalizedRequest.symbol() + ".", normalizedRequest);
        } finally {
            meterRegistry.counter("fundamentals.provider.calls",
                    "provider", PROVIDER, "endpoint", "income-statement", "status", statusTag).increment();
            sample.stop(meterRegistry.timer("fundamentals.provider.duration",
                    "provider", PROVIDER, "endpoint", "income-statement", "status", statusTag));
        }
    }

    List<CompanySymbolMatch> parseSymbolSearchResponse(
            String query,
            HttpStatusCode statusCode,
            String body) {
        if (!statusCode.is2xxSuccessful() || body == null || body.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (!root.isArray() || root.isEmpty()) {
                return List.of();
            }
            List<CompanySymbolMatch> matches = new ArrayList<>();
            int rank = 0;
            for (JsonNode item : root) {
                String symbol = textOrNull(item.path("symbol"));
                String name = textOrDefault(item.path("name"), textOrNull(item.path("companyName")));
                if (symbol == null || symbol.isBlank() || name == null || name.isBlank()) {
                    continue;
                }
                matches.add(new CompanySymbolMatch(
                        name,
                        symbol,
                        textOrNull(item.path("exchange")),
                        PROVIDER,
                        "resolved",
                        symbolConfidence(query, symbol, name, rank),
                        "Resolved from FMP symbol search."));
                rank++;
            }
            return matches;
        } catch (IOException | RuntimeException ex) {
            return List.of();
        }
    }

    FinancialStatementResult parseHttpResponse(
            FinancialStatementRequest request,
            HttpStatusCode statusCode,
            String body) {
        if (statusCode.value() == 401 || statusCode.value() == 403) {
            return FinancialStatementResult.unavailable(PROVIDER, "needs_configuration",
                    "FMP rejected the configured API key or account permissions.", request);
        }
        if (!statusCode.is2xxSuccessful()) {
            return FinancialStatementResult.unavailable(PROVIDER, "provider_error",
                    "FMP income statement lookup returned HTTP " + statusCode.value() + ".", request);
        }
        return parseIncomeStatementResponse(request, body, objectMapper);
    }

    static FinancialStatementResult parseIncomeStatementResponse(
            FinancialStatementRequest request,
            String body,
            ObjectMapper objectMapper) {
        if (body == null || body.isBlank()) {
            return FinancialStatementResult.unavailable(PROVIDER, "unavailable",
                    "FMP returned an empty income statement response.", request);
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (!root.isArray() || root.isEmpty()) {
                return FinancialStatementResult.unavailable(PROVIDER, "unavailable",
                        "No FMP annual income statement rows were available for " + request.symbol() + ".", request);
            }

            List<FinancialStatementRow> rows = new ArrayList<>();
            Set<String> missingFields = new LinkedHashSet<>();
            for (JsonNode item : root) {
                Integer fiscalYear = fiscalYear(item);
                if (fiscalYear == null
                        || (request.startYear() != null && fiscalYear < request.startYear())
                        || (request.endYear() != null && fiscalYear > request.endYear())) {
                    continue;
                }
                FinancialStatementRow row = new FinancialStatementRow(
                        PROVIDER,
                        textOrDefault(item.path("reportedName"),
                                textOrDefault(item.path("companyName"), request.company())),
                        textOrDefault(item.path("symbol"), request.symbol()),
                        textOrNull(item.path("exchange")),
                        fiscalYear,
                        textOrNull(item.path("date")),
                        textOrDefault(item.path("reportedCurrency"),
                                textOrDefault(item.path("currency"), "USD")),
                        "FMP income statement endpoint",
                        "ok",
                        "Annual income statement row retrieved from FMP.",
                        doubleOrNull(item.path("revenue")),
                        doubleOrNull(item.path("netSales")),
                        doubleOrNull(item.path("operatingIncome")),
                        doubleOrNull(item.path("netIncome")),
                        doubleOrNull(item.path("ebitda")),
                        doubleOrNull(item.path("eps")));
                row.missingFields(List.of("revenue", "operatingIncome")).forEach(missingFields::add);
                rows.add(row);
            }
            if (rows.isEmpty()) {
                return FinancialStatementResult.unavailable(PROVIDER, "missing_years",
                        "FMP did not return income statement rows for the requested year range.", request);
            }
            return FinancialStatementResult.success(PROVIDER,
                    "FMP annual income statement rows retrieved.", request, rows, List.copyOf(missingFields));
        } catch (IOException | RuntimeException ex) {
            return FinancialStatementResult.unavailable(PROVIDER, "provider_error",
                    "Failed to parse FMP income statement response for " + request.symbol() + ".", request);
        }
    }

    private static Integer fiscalYear(JsonNode item) {
        JsonNode calendarYear = item.path("calendarYear");
        if (calendarYear.isTextual() && calendarYear.asText().matches("\\d{4}")) {
            return Integer.parseInt(calendarYear.asText());
        }
        if (calendarYear.isIntegralNumber()) {
            return calendarYear.asInt();
        }
        String date = textOrNull(item.path("date"));
        if (date != null) {
            try {
                return LocalDate.parse(date).getYear();
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static int rowLimit(FinancialStatementRequest request) {
        if (request.limit() != null && request.limit() > 0) {
            return request.limit();
        }
        if (request.startYear() != null && request.endYear() != null) {
            return Math.max(5, request.endYear() - request.startYear() + 3);
        }
        return 10;
    }

    private static Double doubleOrNull(JsonNode node) {
        return node.isNumber() ? node.asDouble() : null;
    }

    private static String textOrDefault(JsonNode node, String defaultValue) {
        String value = textOrNull(node);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static String textOrNull(JsonNode node) {
        return node.isTextual() ? node.asText() : null;
    }

    private static double symbolConfidence(String query, String symbol, String name, int rank) {
        String normalizedQuery = normalizeSearchText(query);
        String normalizedSymbol = normalizeSearchText(symbol);
        String normalizedName = normalizeSearchText(name);
        double rankPenalty = Math.min(rank * 0.05, 0.25);
        if (normalizedQuery.equals(normalizedSymbol) || normalizedQuery.equals(normalizedName)) {
            return 0.99 - rankPenalty;
        }
        if (normalizedName.startsWith(normalizedQuery + " ")
                || normalizedName.contains(" " + normalizedQuery + " ")) {
            return 0.90 - rankPenalty;
        }
        if (normalizedName.contains(normalizedQuery) || normalizedSymbol.contains(normalizedQuery)) {
            return 0.80 - rankPenalty;
        }
        return 0.65 - rankPenalty;
    }

    private static String normalizeSearchText(String value) {
        return value == null
                ? ""
                : value.toLowerCase()
                        .replaceAll("[^a-z0-9]+", " ")
                        .trim();
    }

    private static SimpleClientHttpRequestFactory requestFactory(Environment environment) {
        int timeoutMs = environment.getProperty("fundamentals.timeout-ms", Integer.class, 5000);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        return factory;
    }
}

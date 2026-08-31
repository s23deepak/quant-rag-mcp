package com.example.finqa.external;

import java.util.Comparator;
import java.util.List;

public record FinancialStatementResult(
        String provider,
        String status,
        String message,
        String symbol,
        String company,
        List<FinancialStatementRow> rows,
        List<String> missingFields) {

    public FinancialStatementResult {
        rows = rows == null ? List.of() : rows.stream()
                .sorted(Comparator.comparing(FinancialStatementRow::fiscalYear,
                        Comparator.nullsLast(Integer::compareTo)))
                .toList();
        missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
    }

    public static FinancialStatementResult disabled(String provider, String message, FinancialStatementRequest request) {
        return empty(provider, "needs_configuration", message, request);
    }

    public static FinancialStatementResult unavailable(
            String provider,
            String status,
            String message,
            FinancialStatementRequest request) {
        return empty(provider, status, message, request);
    }

    public static FinancialStatementResult success(
            String provider,
            String message,
            FinancialStatementRequest request,
            List<FinancialStatementRow> rows,
            List<String> missingFields) {
        return new FinancialStatementResult(provider, missingFields.isEmpty() ? "ok" : "partial",
                message, request.symbol(), request.company(), rows, missingFields);
    }

    private static FinancialStatementResult empty(
            String provider,
            String status,
            String message,
            FinancialStatementRequest request) {
        return new FinancialStatementResult(provider, status, message,
                request == null ? "" : request.symbol(),
                request == null ? "" : request.company(),
                List.of(),
                List.of());
    }
}

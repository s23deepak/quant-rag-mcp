package com.example.finqa.external;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record FinancialStatementRow(
        String provider,
        String company,
        String symbol,
        String exchange,
        Integer fiscalYear,
        String fiscalDate,
        String reportedCurrency,
        String sourceLabel,
        String status,
        String message,
        Double revenue,
        Double netSales,
        Double operatingIncome,
        Double netIncome,
        Double ebitda,
        Double eps) {

    public Map<String, Double> presentFields() {
        Map<String, Double> fields = new LinkedHashMap<>();
        putIfPresent(fields, "revenue", revenue);
        putIfPresent(fields, "netSales", netSales);
        putIfPresent(fields, "operatingIncome", operatingIncome);
        putIfPresent(fields, "netIncome", netIncome);
        putIfPresent(fields, "ebitda", ebitda);
        putIfPresent(fields, "eps", eps);
        return fields;
    }

    public List<String> missingFields(List<String> requiredFields) {
        return requiredFields.stream()
                .filter(field -> value(field) == null)
                .toList();
    }

    public Double value(String field) {
        return switch (field) {
            case "revenue" -> revenue;
            case "netSales" -> netSales;
            case "operatingIncome" -> operatingIncome;
            case "netIncome" -> netIncome;
            case "ebitda" -> ebitda;
            case "eps" -> eps;
            default -> null;
        };
    }

    private static void putIfPresent(Map<String, Double> fields, String field, Double value) {
        if (value != null) {
            fields.put(field, value);
        }
    }
}

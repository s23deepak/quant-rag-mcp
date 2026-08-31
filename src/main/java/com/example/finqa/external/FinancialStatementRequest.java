package com.example.finqa.external;

import java.util.Locale;

public record FinancialStatementRequest(
        String symbol,
        String company,
        Integer startYear,
        Integer endYear,
        String statementType,
        String period,
        Integer limit) {

    public FinancialStatementRequest {
        symbol = symbol == null ? "" : symbol.trim().toUpperCase(Locale.ROOT);
        company = company == null ? "" : company.trim();
        statementType = statementType == null || statementType.isBlank() ? "income_statement" : statementType.trim();
        period = period == null || period.isBlank() ? "annual" : period.trim();
    }

    public static FinancialStatementRequest annualIncomeStatement(
            String symbol,
            String company,
            Integer startYear,
            Integer endYear) {
        return new FinancialStatementRequest(symbol, company, startYear, endYear,
                "income_statement", "annual", null);
    }
}

package com.example.finqa.external;

import java.util.List;

public interface FinancialStatementProvider {

    String name();

    default List<CompanySymbolMatch> searchSymbols(String query) {
        return List.of();
    }

    FinancialStatementResult incomeStatements(FinancialStatementRequest request);
}

package com.example.finqa.external;

public enum FinancialStatementField {
    REVENUE("revenue"),
    NET_SALES("netSales"),
    OPERATING_INCOME("operatingIncome"),
    NET_INCOME("netIncome"),
    EBITDA("ebitda"),
    EPS("eps");

    private final String fieldName;

    FinancialStatementField(String fieldName) {
        this.fieldName = fieldName;
    }

    public String fieldName() {
        return fieldName;
    }
}

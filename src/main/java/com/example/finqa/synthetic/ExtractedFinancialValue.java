package com.example.finqa.synthetic;

public record ExtractedFinancialValue(
        String field,
        Double value,
        String company,
        String ticker,
        Integer fiscalYear,
        String docId,
        String status,
        String snippet,
        String sourceType,
        String provider,
        String currency) {

    public ExtractedFinancialValue(
            String field,
            Double value,
            String company,
            String ticker,
            Integer fiscalYear,
            String docId,
            String status,
            String snippet) {
        this(field, value, company, ticker, fiscalYear, docId, status, snippet,
                "synthetic-filings", "synthetic-filings", null);
    }
}

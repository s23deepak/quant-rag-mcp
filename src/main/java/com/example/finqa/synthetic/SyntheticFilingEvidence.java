package com.example.finqa.synthetic;

import java.util.Map;

public record SyntheticFilingEvidence(
        String docId,
        String company,
        String ticker,
        Integer fiscalYear,
        String documentType,
        String snippet,
        Map<String, Double> facts,
        String sourceType,
        String provider,
        String currency,
        String sourceLabel) {

    public SyntheticFilingEvidence(
            String docId,
            String company,
            String ticker,
            Integer fiscalYear,
            String documentType,
            String snippet,
            Map<String, Double> facts) {
        this(docId, company, ticker, fiscalYear, documentType, snippet, facts,
                "synthetic-filings", "synthetic-filings", null, docId);
    }
}

package com.example.finqa.synthetic;

import java.util.Map;

public record SyntheticFiling(
        String docId,
        String company,
        String ticker,
        Integer fiscalYear,
        String documentType,
        String text,
        Map<String, Double> facts) {
}

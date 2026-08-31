package com.example.finqa.analysis;

import java.util.List;

public record AnalysisResponse(
        String prompt,
        String status,
        String metric,
        String tool,
        List<NumberEntry> extractedNumbers,
        Double result,
        String answer,
        List<String> missingInputs) {
}

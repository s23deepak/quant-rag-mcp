package com.example.finqa.analysis;

import java.util.List;

public record ResearchResponse(
        String prompt,
        String status,
        String intent,
        String memo,
        List<ResearchMetricResult> metrics,
        List<ResearchEvidence> evidence,
        ResearchEvaluation evaluation,
        List<CalculationTrace> calculationTrace,
        List<String> missingInputs,
        List<String> nextActions) {
}

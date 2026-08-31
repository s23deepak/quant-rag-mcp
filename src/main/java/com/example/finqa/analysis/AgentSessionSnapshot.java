package com.example.finqa.analysis;

import java.util.List;

import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;

public record AgentSessionSnapshot(
        String sessionId,
        List<String> messages,
        List<String> knownTickers,
        List<String> latestTickers,
        List<Integer> knownYears,
        List<SyntheticFilingEvidence> evidence,
        List<ExtractedFinancialValue> extractedValues,
        List<AgentMetricResult> metrics,
        List<AgentToolCall> toolCalls,
        List<CalculationTrace> calculationTrace,
        String latestAnswer) {
}

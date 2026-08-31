package com.example.finqa.analysis;

import java.util.List;

import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;

public record AgentChatResponse(
        String sessionId,
        String status,
        String answer,
        String intent,
        List<AgentPlanStep> plan,
        List<SyntheticFilingEvidence> evidence,
        List<ExtractedFinancialValue> extractedValues,
        List<AgentMetricResult> metrics,
        List<AgentToolCall> toolCalls,
        List<CalculationTrace> calculationTrace,
        AgentEvaluation evaluation,
        List<String> nextActions) {
}

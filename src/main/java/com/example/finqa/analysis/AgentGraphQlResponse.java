package com.example.finqa.analysis;

import java.util.List;

import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;

public record AgentGraphQlResponse(
        String sessionId,
        String status,
        String answer,
        String intent,
        List<AgentPlanStep> plan,
        List<SyntheticFilingEvidence> evidence,
        List<ExtractedFinancialValue> extractedValues,
        List<AgentMetricResult> metrics,
        List<AgentGraphQlToolCall> toolCalls,
        List<CalculationTrace> calculationTrace,
        AgentEvaluation evaluation,
        List<String> nextActions) {

    static AgentGraphQlResponse from(AgentChatResponse response) {
        return new AgentGraphQlResponse(
                response.sessionId(),
                response.status(),
                response.answer(),
                response.intent(),
                response.plan(),
                response.evidence(),
                response.extractedValues(),
                response.metrics(),
                response.toolCalls().stream().map(AgentGraphQlToolCall::from).toList(),
                response.calculationTrace(),
                response.evaluation(),
                response.nextActions());
    }
}

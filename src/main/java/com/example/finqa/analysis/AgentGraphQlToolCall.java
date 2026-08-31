package com.example.finqa.analysis;

public record AgentGraphQlToolCall(
        String tool,
        String inputSummary,
        String outputSummary,
        String status,
        Long durationMs) {

    static AgentGraphQlToolCall from(AgentToolCall toolCall) {
        return new AgentGraphQlToolCall(
                toolCall.tool(),
                String.valueOf(toolCall.inputs()),
                String.valueOf(toolCall.output()),
                toolCall.status(),
                toolCall.durationMs());
    }
}

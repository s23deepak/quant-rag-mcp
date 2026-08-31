package com.example.finqa.analysis;

import java.util.List;
import java.util.Map;

import com.example.finqa.external.CompanySymbolMatch;

record AssistantRouteToolContext(
        List<AgentToolCall> toolCalls,
        Map<String, CompanySymbolMatch> symbolMatches) {

    AssistantRouteToolContext {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        symbolMatches = symbolMatches == null ? Map.of() : Map.copyOf(symbolMatches);
    }
}

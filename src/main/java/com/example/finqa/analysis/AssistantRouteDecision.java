package com.example.finqa.analysis;

import java.util.Locale;
import java.util.List;
import java.util.Set;

public record AssistantRouteDecision(
        String workflow,
        String reason,
        List<AssistantToolCallRequest> toolCalls) {

    private static final Set<String> ROUTABLE_WORKFLOWS = Set.of("agent", "research", "calculation");

    public AssistantRouteDecision {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public AssistantRouteDecision(String workflow, String reason) {
        this(workflow, reason, List.of());
    }

    public static AssistantRouteDecision unavailable(String reason) {
        return new AssistantRouteDecision(null, reason);
    }

    public boolean routable() {
        return ROUTABLE_WORKFLOWS.contains(normalizedWorkflow());
    }

    public String normalizedWorkflow() {
        String normalized = workflow == null ? "" : workflow.trim().toLowerCase(Locale.ROOT);
        if (ROUTABLE_WORKFLOWS.contains(normalized)) {
            return normalized;
        }
        if (normalized.contains("agent")) {
            return "agent";
        }
        if (normalized.contains("research")) {
            return "research";
        }
        if (normalized.contains("calculation")) {
            return "calculation";
        }
        return normalized;
    }
}

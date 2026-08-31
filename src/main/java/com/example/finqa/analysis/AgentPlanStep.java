package com.example.finqa.analysis;

public record AgentPlanStep(
        String id,
        String type,
        String description,
        String status) {

    public AgentPlanStep withStatus(String nextStatus) {
        return new AgentPlanStep(id, type, description, nextStatus);
    }
}

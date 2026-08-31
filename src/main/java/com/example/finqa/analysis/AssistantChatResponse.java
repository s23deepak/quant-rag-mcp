package com.example.finqa.analysis;

public record AssistantChatResponse(
        String workflow,
        String sessionId,
        String status,
        String answer,
        AnalysisResponse analysis,
        ResearchResponse research,
        AgentChatResponse agent,
        String routeSource,
        String routeReason) {

    public static AssistantChatResponse calculation(AnalysisResponse analysis) {
        return new AssistantChatResponse(
                "calculation",
                null,
                analysis.status(),
                analysis.answer(),
                analysis,
                null,
                null,
                null,
                null);
    }

    public static AssistantChatResponse research(ResearchResponse research) {
        return new AssistantChatResponse(
                "research",
                null,
                research.status(),
                research.memo(),
                null,
                research,
                null,
                null,
                null);
    }

    public static AssistantChatResponse agent(AgentChatResponse agent) {
        return new AssistantChatResponse(
                "agent",
                agent.sessionId(),
                agent.status(),
                agent.answer(),
                null,
                null,
                agent,
                null,
                null);
    }

    public AssistantChatResponse withRoute(String routeSource, String routeReason) {
        return new AssistantChatResponse(
                workflow,
                sessionId,
                status,
                answer,
                analysis,
                research,
                agent,
                routeSource,
                routeReason);
    }
}

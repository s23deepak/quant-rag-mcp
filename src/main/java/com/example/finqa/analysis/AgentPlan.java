package com.example.finqa.analysis;

import java.util.List;
import java.util.Map;

public record AgentPlan(
        String status,
        String intent,
        List<String> tickers,
        Integer startYear,
        Integer endYear,
        String metric,
        List<String> requiredFields,
        List<AgentPlanStep> steps,
        List<String> warnings,
        String dataSource,
        Map<String, String> companyByTicker) {

    public AgentPlan {
        companyByTicker = companyByTicker == null ? Map.of() : Map.copyOf(companyByTicker);
    }

    public AgentPlan(
            String status,
            String intent,
            List<String> tickers,
            Integer startYear,
            Integer endYear,
            String metric,
            List<String> requiredFields,
            List<AgentPlanStep> steps,
            List<String> warnings) {
        this(status, intent, tickers, startYear, endYear, metric, requiredFields, steps, warnings,
                "synthetic-filings", Map.of());
    }

    public AgentPlan(
            String status,
            String intent,
            List<String> tickers,
            Integer startYear,
            Integer endYear,
            String metric,
            List<String> requiredFields,
            List<AgentPlanStep> steps,
            List<String> warnings,
            String dataSource) {
        this(status, intent, tickers, startYear, endYear, metric, requiredFields, steps, warnings,
                dataSource, Map.of());
    }
}

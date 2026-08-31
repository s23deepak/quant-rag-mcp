package com.example.finqa.analysis;

import java.util.List;

public record AgentMetricResult(
        String company,
        String ticker,
        String metric,
        String period,
        String tool,
        Double result,
        String unit,
        List<NumberEntry> inputs) {
}

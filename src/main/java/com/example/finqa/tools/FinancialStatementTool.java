package com.example.finqa.tools;

import com.example.finqa.external.FinancialStatementProvider;
import com.example.finqa.external.FinancialStatementRequest;
import com.example.finqa.external.FinancialStatementResult;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class FinancialStatementTool {

    private final FinancialStatementProvider provider;
    private final MeterRegistry meterRegistry;

    public FinancialStatementTool(FinancialStatementProvider provider, MeterRegistry meterRegistry) {
        this.provider = provider;
        this.meterRegistry = meterRegistry;
    }

    @McpTool(
        name = "get-financial-statements",
        description = "Retrieves normalized annual income statement rows for a company symbol and year range."
    )
    public FinancialStatementResult getFinancialStatements(
            @McpToolParam(description = "Ticker symbol, such as AAPL or MSFT", required = true)
            String symbol,
            @McpToolParam(description = "Optional company name", required = false)
            String company,
            @McpToolParam(description = "Optional first fiscal year", required = false)
            Integer startYear,
            @McpToolParam(description = "Optional last fiscal year", required = false)
            Integer endYear,
            @McpToolParam(description = "Statement type; only income_statement is supported in this slice", required = false)
            String statementType,
            @McpToolParam(description = "Period; only annual is supported in this slice", required = false)
            String period) {

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            FinancialStatementResult result = provider.incomeStatements(new FinancialStatementRequest(
                    symbol, company, startYear, endYear, statementType, period, null));
            meterRegistry.counter("mcp.tool.calls", "tool", "get-financial-statements").increment();
            return result;
        } finally {
            sample.stop(meterRegistry.timer("mcp.tool.duration", "tool", "get-financial-statements"));
        }
    }
}

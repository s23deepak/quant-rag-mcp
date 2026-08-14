package com.example.finqa.tools;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/**
 * Deterministic financial math tools exposed via MCP.
 *
 * <p>The Program-of-Thought pattern instructs the LLM to call these plain
 * Java methods <em>instead of</em> doing arithmetic itself. The LLM is only
 * responsible for extracting numbers from the RAG tool's output and passing
 * them in. This guarantees reproducible, auditable calculations.
 *
 * <p>All methods are defensive against divide-by-zero and return {@code 0.0}
 * rather than throwing — keeping the LLM orchestration resilient.
 */
@Component
public class FinancialMathTools {

    private final MeterRegistry meterRegistry;

    public FinancialMathTools(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    private double timedCalculation(String toolName, java.util.function.Supplier<Double> calculation) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            double result = calculation.get();
            meterRegistry.counter("mcp.tool.calls", "tool", toolName).increment();
            return result;
        } finally {
            sample.stop(meterRegistry.timer("mcp.tool.duration", "tool", toolName));
        }
    }

    @McpTool(
        name = "calculate-operating-margin",
        description = "Deterministically calculates Operating Margin as a percentage. " +
                      "Formula: (Operating Income / Net Sales) * 100. " +
                      "Use this after extracting Operating Income and Net Sales from FinQA filings."
    )
    public double calculateOperatingMargin(
            @McpToolParam(description = "Operating Income extracted from the filing text", required = true)
            double operatingIncome,
            @McpToolParam(description = "Net Sales / Revenue extracted from the filing text", required = true)
            double netSales) {

        return timedCalculation("calculate-operating-margin", () -> {
            if (netSales == 0) return 0.0;
            return (operatingIncome / netSales) * 100.0;
        });
    }

    @McpTool(
        name = "calculate-debt-to-equity",
        description = "Deterministically calculates the Debt-to-Equity ratio. " +
                      "Formula: Total Liabilities / Total Shareholder Equity."
    )
    public double calculateDebtToEquity(
            @McpToolParam(description = "Total Liabilities extracted from the filing text", required = true)
            double totalLiabilities,
            @McpToolParam(description = "Total Shareholder Equity extracted from the filing text", required = true)
            double totalShareholderEquity) {

        return timedCalculation("calculate-debt-to-equity", () -> {
            if (totalShareholderEquity == 0) return 0.0;
            return totalLiabilities / totalShareholderEquity;
        });
    }

    @McpTool(
        name = "calculate-current-ratio",
        description = "Deterministically calculates the Current Ratio (liquidity). " +
                      "Formula: Current Assets / Current Liabilities."
    )
    public double calculateCurrentRatio(
            @McpToolParam(description = "Current Assets extracted from the filing text", required = true)
            double currentAssets,
            @McpToolParam(description = "Current Liabilities extracted from the filing text", required = true)
            double currentLiabilities) {

        return timedCalculation("calculate-current-ratio", () -> {
            if (currentLiabilities == 0) return 0.0;
            return currentAssets / currentLiabilities;
        });
    }

    @McpTool(
        name = "calculate-quick-ratio",
        description = "Deterministically calculates the Quick Ratio (acid-test). " +
                      "Formula: (Current Assets - Inventory) / Current Liabilities. " +
                      "A stricter liquidity measure than the Current Ratio."
    )
    public double calculateQuickRatio(
            @McpToolParam(description = "Current Assets extracted from the filing text", required = true)
            double currentAssets,
            @McpToolParam(description = "Inventory extracted from the filing text", required = true)
            double inventory,
            @McpToolParam(description = "Current Liabilities extracted from the filing text", required = true)
            double currentLiabilities) {

        return timedCalculation("calculate-quick-ratio", () -> {
            if (currentLiabilities == 0) return 0.0;
            return (currentAssets - inventory) / currentLiabilities;
        });
    }

    @McpTool(
        name = "calculate-roe",
        description = "Deterministically calculates Return on Equity as a percentage. " +
                      "Formula: (Net Income / Shareholder Equity) * 100."
    )
    public double calculateReturnOnEquity(
            @McpToolParam(description = "Net Income extracted from the filing text", required = true)
            double netIncome,
            @McpToolParam(description = "Average Shareholder Equity extracted from the filing text", required = true)
            double shareholderEquity) {

        return timedCalculation("calculate-roe", () -> {
            if (shareholderEquity == 0) return 0.0;
            return (netIncome / shareholderEquity) * 100.0;
        });
    }

    @McpTool(
        name = "calculate-percentage-change",
        description = "Deterministically calculates the percentage change between two values. " +
                      "Formula: ((newValue - oldValue) / oldValue) * 100. " +
                      "Useful for year-over-year growth metrics."
    )
    public double calculatePercentageChange(
            @McpToolParam(description = "The old/previous value", required = true) double oldValue,
            @McpToolParam(description = "The new/current value", required = true) double newValue) {

        return timedCalculation("calculate-percentage-change", () -> {
            if (oldValue == 0) return 0.0;
            return ((newValue - oldValue) / oldValue) * 100.0;
        });
    }

    @McpTool(
        name = "calculate-eps",
        description = "Deterministically calculates Earnings Per Share. " +
                      "Formula: Net Income / Weighted Average Shares Outstanding."
    )
    public double calculateEps(
            @McpToolParam(description = "Net Income extracted from the filing text", required = true)
            double netIncome,
            @McpToolParam(description = "Weighted Average Shares Outstanding extracted from the filing text",
                          required = true)
            double weightedAverageShares) {

        return timedCalculation("calculate-eps", () -> {
            if (weightedAverageShares == 0) return 0.0;
            return netIncome / weightedAverageShares;
        });
    }

    @McpTool(
        name = "calculate-pe-ratio",
        description = "Deterministically calculates the Price-to-Earnings (P/E) Ratio. " +
                      "Formula: Market Price per Share / Earnings Per Share."
    )
    public double calculatePeRatio(
            @McpToolParam(description = "Market Price per Share", required = true)
            double marketPricePerShare,
            @McpToolParam(description = "Earnings Per Share", required = true)
            double earningsPerShare) {

        return timedCalculation("calculate-pe-ratio", () -> {
            if (earningsPerShare == 0) return 0.0;
            return marketPricePerShare / earningsPerShare;
        });
    }

    @McpTool(
        name = "calculate-ebitda-margin",
        description = "Deterministically calculates EBITDA Margin as a percentage. " +
                      "Formula: (EBITDA / Net Sales) * 100."
    )
    public double calculateEbitdaMargin(
            @McpToolParam(description = "EBITDA extracted from the filing text", required = true)
            double ebitda,
            @McpToolParam(description = "Net Sales / Revenue extracted from the filing text", required = true)
            double netSales) {

        return timedCalculation("calculate-ebitda-margin", () -> {
            if (netSales == 0) return 0.0;
            return (ebitda / netSales) * 100.0;
        });
    }
}

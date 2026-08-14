package com.example.finqa.demo;

import java.util.Map;

import com.example.finqa.tools.FinancialMathTools;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Demo REST endpoint that showcases the full Program-of-Thought orchestration.
 *
 * <p>This controller bypasses the MCP protocol and directly invokes the
 * deterministic math tools, making it easy to demo the calculation layer
 * without setting up an MCP client. In production, the LLM would call these
 * same methods via the MCP server.</p>
 *
 * <p>Example usage:</p>
 * <pre>
 * GET /api/analyze/operating-margin?operatingIncome=12345&netSales=45678
 * </pre>
 */
@RestController
@RequestMapping("/api/analyze")
public class DemoController {

    private final FinancialMathTools mathTools;

    public DemoController(FinancialMathTools mathTools) {
        this.mathTools = mathTools;
    }

    @GetMapping("/operating-margin")
    public Map<String, Object> operatingMargin(
            @RequestParam double operatingIncome,
            @RequestParam double netSales) {

        double result = mathTools.calculateOperatingMargin(operatingIncome, netSales);
        return Map.of(
                "query", "What is the operating margin?",
                "extractedNumbers", Map.of("operatingIncome", operatingIncome, "netSales", netSales),
                "tool", "calculate-operating-margin",
                "result", result,
                "answer", String.format("The operating margin is %.2f%%", result)
        );
    }

    @GetMapping("/debt-to-equity")
    public Map<String, Object> debtToEquity(
            @RequestParam double totalLiabilities,
            @RequestParam double totalShareholderEquity) {

        double result = mathTools.calculateDebtToEquity(totalLiabilities, totalShareholderEquity);
        return Map.of(
                "query", "What is the debt-to-equity ratio?",
                "extractedNumbers", Map.of("totalLiabilities", totalLiabilities, "totalShareholderEquity", totalShareholderEquity),
                "tool", "calculate-debt-to-equity",
                "result", result,
                "answer", String.format("The debt-to-equity ratio is %.2f", result)
        );
    }

    @GetMapping("/current-ratio")
    public Map<String, Object> currentRatio(
            @RequestParam double currentAssets,
            @RequestParam double currentLiabilities) {

        double result = mathTools.calculateCurrentRatio(currentAssets, currentLiabilities);
        return Map.of(
                "query", "What is the current ratio?",
                "extractedNumbers", Map.of("currentAssets", currentAssets, "currentLiabilities", currentLiabilities),
                "tool", "calculate-current-ratio",
                "result", result,
                "answer", String.format("The current ratio is %.2f", result)
        );
    }

    @GetMapping("/quick-ratio")
    public Map<String, Object> quickRatio(
            @RequestParam double currentAssets,
            @RequestParam double inventory,
            @RequestParam double currentLiabilities) {

        double result = mathTools.calculateQuickRatio(currentAssets, inventory, currentLiabilities);
        return Map.of(
                "query", "What is the quick ratio?",
                "extractedNumbers", Map.of("currentAssets", currentAssets, "inventory", inventory, "currentLiabilities", currentLiabilities),
                "tool", "calculate-quick-ratio",
                "result", result,
                "answer", String.format("The quick ratio is %.2f", result)
        );
    }

    @GetMapping("/roe")
    public Map<String, Object> roe(
            @RequestParam double netIncome,
            @RequestParam double shareholderEquity) {

        double result = mathTools.calculateReturnOnEquity(netIncome, shareholderEquity);
        return Map.of(
                "query", "What is the return on equity?",
                "extractedNumbers", Map.of("netIncome", netIncome, "shareholderEquity", shareholderEquity),
                "tool", "calculate-roe",
                "result", result,
                "answer", String.format("The return on equity is %.2f%%", result)
        );
    }

    @GetMapping("/eps")
    public Map<String, Object> eps(
            @RequestParam double netIncome,
            @RequestParam double weightedAverageShares) {

        double result = mathTools.calculateEps(netIncome, weightedAverageShares);
        return Map.of(
                "query", "What is the earnings per share?",
                "extractedNumbers", Map.of("netIncome", netIncome, "weightedAverageShares", weightedAverageShares),
                "tool", "calculate-eps",
                "result", result,
                "answer", String.format("The earnings per share is $%.2f", result)
        );
    }

    @GetMapping("/percentage-change")
    public Map<String, Object> percentageChange(
            @RequestParam double oldValue,
            @RequestParam double newValue) {

        double result = mathTools.calculatePercentageChange(oldValue, newValue);
        return Map.of(
                "query", "What is the percentage change?",
                "extractedNumbers", Map.of("oldValue", oldValue, "newValue", newValue),
                "tool", "calculate-percentage-change",
                "result", result,
                "answer", String.format("The percentage change is %.2f%%", result)
        );
    }

    @GetMapping("/pe-ratio")
    public Map<String, Object> peRatio(
            @RequestParam double marketPricePerShare,
            @RequestParam double earningsPerShare) {

        double result = mathTools.calculatePeRatio(marketPricePerShare, earningsPerShare);
        return Map.of(
                "query", "What is the P/E ratio?",
                "extractedNumbers", Map.of("marketPricePerShare", marketPricePerShare, "earningsPerShare", earningsPerShare),
                "tool", "calculate-pe-ratio",
                "result", result,
                "answer", String.format("The P/E ratio is %.2f", result)
        );
    }

    @GetMapping("/ebitda-margin")
    public Map<String, Object> ebitdaMargin(
            @RequestParam double ebitda,
            @RequestParam double netSales) {

        double result = mathTools.calculateEbitdaMargin(ebitda, netSales);
        return Map.of(
                "query", "What is the EBITDA margin?",
                "extractedNumbers", Map.of("ebitda", ebitda, "netSales", netSales),
                "tool", "calculate-ebitda-margin",
                "result", result,
                "answer", String.format("The EBITDA margin is %.2f%%", result)
        );
    }
}

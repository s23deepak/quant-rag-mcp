package com.example.finqa.analysis;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.example.finqa.tools.FinancialMathTools;

import org.springframework.stereotype.Service;

@Service
public class PromptAnalysisService {

    private final FinancialMathTools mathTools;
    private final CalculationPromptInterpreter promptInterpreter;

    public PromptAnalysisService(FinancialMathTools mathTools, CalculationPromptInterpreter promptInterpreter) {
        this.mathTools = mathTools;
        this.promptInterpreter = promptInterpreter;
    }

    public AnalysisResponse analyze(String prompt) {
        String normalizedPrompt = prompt == null ? "" : prompt.trim();
        if (normalizedPrompt.isBlank()) {
            return missing(normalizedPrompt, null, List.of("prompt"),
                    "Ask a financial calculation question and include the needed numbers.");
        }

        CalculationPromptInterpretation interpretation = promptInterpreter.interpret(normalizedPrompt);
        if (interpretation == null || "needs_configuration".equalsIgnoreCase(nullToBlank(interpretation.status()))) {
            return missing(normalizedPrompt, null, List.of("LLM calculation interpreter"),
                    "I need the LLM calculation interpreter to identify the metric and inputs before calculating.");
        }

        Metric metric = Metric.from(interpretation.metric());
        if (metric == null) {
            return missing(normalizedPrompt, null, List.of("supported metric"),
                    "I can calculate operating margin, debt-to-equity, current ratio, quick ratio, ROE, percentage change, EPS, P/E ratio, and EBITDA margin.");
        }

        Map<String, Double> extractedNumbers = validatedInputs(metric, interpretation.inputs());
        List<String> missingInputs = metric.inputs().stream()
                .filter(input -> !extractedNumbers.containsKey(input))
                .toList();
        if (!missingInputs.isEmpty()) {
            return missing(normalizedPrompt, metric, missingInputs,
                    "I found the metric, but need more numbers to calculate it.");
        }

        double result = calculate(metric, extractedNumbers);
        return new AnalysisResponse(
                normalizedPrompt,
                "complete",
                metric.label(),
                metric.tool(),
                numberEntries(extractedNumbers),
                result,
                metric.answer(result),
                List.of());
    }

    private AnalysisResponse missing(String prompt, Metric metric, List<String> missingInputs, String answer) {
        return new AnalysisResponse(
                prompt,
                "needs_input",
                metric == null ? null : metric.label(),
                metric == null ? null : metric.tool(),
                List.of(),
                null,
                answer,
                missingInputs);
    }

    private Map<String, Double> validatedInputs(Metric metric, Map<String, Double> interpretedInputs) {
        Map<String, Double> extractedNumbers = new LinkedHashMap<>();
        Map<String, Double> inputs = interpretedInputs == null ? Map.of() : interpretedInputs;
        for (String input : metric.inputs()) {
            Double value = inputs.get(input);
            if (value != null) {
                extractedNumbers.put(input, value);
            }
        }
        return extractedNumbers;
    }

    private double calculate(Metric metric, Map<String, Double> values) {
        return switch (metric) {
            case OPERATING_MARGIN -> mathTools.calculateOperatingMargin(
                    values.get("operatingIncome"), values.get("netSales"));
            case DEBT_TO_EQUITY -> mathTools.calculateDebtToEquity(
                    values.get("totalLiabilities"), values.get("totalShareholderEquity"));
            case CURRENT_RATIO -> mathTools.calculateCurrentRatio(
                    values.get("currentAssets"), values.get("currentLiabilities"));
            case QUICK_RATIO -> mathTools.calculateQuickRatio(
                    values.get("currentAssets"), values.get("inventory"), values.get("currentLiabilities"));
            case ROE -> mathTools.calculateReturnOnEquity(
                    values.get("netIncome"), values.get("shareholderEquity"));
            case PERCENTAGE_CHANGE -> mathTools.calculatePercentageChange(
                    values.get("oldValue"), values.get("newValue"));
            case EPS -> mathTools.calculateEps(
                    values.get("netIncome"), values.get("weightedAverageShares"));
            case PE_RATIO -> mathTools.calculatePeRatio(
                    values.get("marketPricePerShare"), values.get("earningsPerShare"));
            case EBITDA_MARGIN -> mathTools.calculateEbitdaMargin(
                    values.get("ebitda"), values.get("netSales"));
        };
    }

    private enum Metric {
        OPERATING_MARGIN("Operating margin", "calculate-operating-margin",
                List.of("operatingIncome", "netSales"), result -> "The operating margin is %.2f%%".formatted(result)),
        DEBT_TO_EQUITY("Debt-to-equity ratio", "calculate-debt-to-equity",
                List.of("totalLiabilities", "totalShareholderEquity"), result -> "The debt-to-equity ratio is %.2f".formatted(result)),
        CURRENT_RATIO("Current ratio", "calculate-current-ratio",
                List.of("currentAssets", "currentLiabilities"), result -> "The current ratio is %.2f".formatted(result)),
        QUICK_RATIO("Quick ratio", "calculate-quick-ratio",
                List.of("currentAssets", "inventory", "currentLiabilities"), result -> "The quick ratio is %.2f".formatted(result)),
        ROE("Return on equity", "calculate-roe",
                List.of("netIncome", "shareholderEquity"), result -> "The return on equity is %.2f%%".formatted(result)),
        PERCENTAGE_CHANGE("Percentage change", "calculate-percentage-change",
                List.of("oldValue", "newValue"), result -> "The percentage change is %.2f%%".formatted(result)),
        EPS("Earnings per share", "calculate-eps",
                List.of("netIncome", "weightedAverageShares"), result -> "The earnings per share is $%.2f".formatted(result)),
        PE_RATIO("P/E ratio", "calculate-pe-ratio",
                List.of("marketPricePerShare", "earningsPerShare"), result -> "The P/E ratio is %.2f".formatted(result)),
        EBITDA_MARGIN("EBITDA margin", "calculate-ebitda-margin",
                List.of("ebitda", "netSales"), result -> "The EBITDA margin is %.2f%%".formatted(result));

        private final String label;
        private final String tool;
        private final List<String> inputs;
        private final java.util.function.Function<Double, String> answerFormatter;

        Metric(String label, String tool, List<String> inputs, java.util.function.Function<Double, String> answerFormatter) {
            this.label = label;
            this.tool = tool;
            this.inputs = inputs;
            this.answerFormatter = answerFormatter;
        }

        String label() {
            return label;
        }

        String tool() {
            return tool;
        }

        List<String> inputs() {
            return inputs;
        }

        String answer(double result) {
            return answerFormatter.apply(result);
        }

        static Metric from(String value) {
            String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace("-", "_");
            return switch (normalized) {
                case "operating_margin" -> OPERATING_MARGIN;
                case "debt_to_equity" -> DEBT_TO_EQUITY;
                case "current_ratio" -> CURRENT_RATIO;
                case "quick_ratio" -> QUICK_RATIO;
                case "roe", "return_on_equity" -> ROE;
                case "percentage_change" -> PERCENTAGE_CHANGE;
                case "eps", "earnings_per_share" -> EPS;
                case "pe_ratio", "p_e_ratio", "price_to_earnings" -> PE_RATIO;
                case "ebitda_margin" -> EBITDA_MARGIN;
                default -> null;
            };
        }
    }

    private List<NumberEntry> numberEntries(Map<String, Double> extractedNumbers) {
        return extractedNumbers.entrySet()
                .stream()
                .map(entry -> new NumberEntry(entry.getKey(), entry.getValue()))
                .toList();
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }
}

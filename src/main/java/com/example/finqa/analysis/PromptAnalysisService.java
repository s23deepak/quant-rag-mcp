package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.finqa.tools.FinancialMathTools;

import org.springframework.stereotype.Service;

@Service
public class PromptAnalysisService {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("[-+]?\\$?\\d[\\d,]*(?:\\.\\d+)?%?");

    private final FinancialMathTools mathTools;

    public PromptAnalysisService(FinancialMathTools mathTools) {
        this.mathTools = mathTools;
    }

    public AnalysisResponse analyze(String prompt) {
        String normalizedPrompt = prompt == null ? "" : prompt.trim();
        if (normalizedPrompt.isBlank()) {
            return missing(normalizedPrompt, null, List.of("prompt"),
                    "Ask a financial calculation question and include the needed numbers.");
        }

        Metric metric = detectMetric(normalizedPrompt);
        if (metric == null) {
            return missing(normalizedPrompt, null, List.of("supported metric"),
                    "I can calculate operating margin, debt-to-equity, current ratio, quick ratio, ROE, percentage change, EPS, P/E ratio, and EBITDA margin.");
        }

        List<Double> values = extractNumbers(normalizedPrompt);
        if (values.size() < metric.inputs().size()) {
            return missing(normalizedPrompt, metric, metric.inputs().subList(values.size(), metric.inputs().size()),
                    "I found the metric, but need more numbers to calculate it.");
        }

        Map<String, Double> extractedNumbers = new LinkedHashMap<>();
        for (int i = 0; i < metric.inputs().size(); i++) {
            extractedNumbers.put(metric.inputs().get(i), values.get(i));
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

    private Metric detectMetric(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (lower.contains("operating margin")) {
            return Metric.OPERATING_MARGIN;
        }
        if (lower.contains("debt") && lower.contains("equity")) {
            return Metric.DEBT_TO_EQUITY;
        }
        if (lower.contains("quick ratio") || lower.contains("acid-test") || lower.contains("acid test")) {
            return Metric.QUICK_RATIO;
        }
        if (lower.contains("current ratio")) {
            return Metric.CURRENT_RATIO;
        }
        if (lower.contains("return on equity") || lower.contains("roe")) {
            return Metric.ROE;
        }
        if (lower.contains("percentage change") || lower.contains("percent change") || lower.contains("growth")) {
            return Metric.PERCENTAGE_CHANGE;
        }
        if (lower.contains("earnings per share") || lower.contains("eps")) {
            return Metric.EPS;
        }
        if (lower.contains("p/e") || lower.contains("pe ratio") || lower.contains("price-to-earnings")
                || lower.contains("price to earnings")) {
            return Metric.PE_RATIO;
        }
        if (lower.contains("ebitda margin")) {
            return Metric.EBITDA_MARGIN;
        }
        return null;
    }

    private List<Double> extractNumbers(String prompt) {
        Matcher matcher = NUMBER_PATTERN.matcher(prompt);
        List<Double> numbers = new ArrayList<>();
        while (matcher.find()) {
            String token = matcher.group()
                    .replace("$", "")
                    .replace(",", "")
                    .replace("%", "");
            numbers.add(Double.parseDouble(token));
        }
        return numbers;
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
    }

    private List<NumberEntry> numberEntries(Map<String, Double> extractedNumbers) {
        return extractedNumbers.entrySet()
                .stream()
                .map(entry -> new NumberEntry(entry.getKey(), entry.getValue()))
                .toList();
    }
}

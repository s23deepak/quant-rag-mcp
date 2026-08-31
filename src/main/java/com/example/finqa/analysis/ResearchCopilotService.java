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
public class ResearchCopilotService {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("[-+]?\\$?\\d[\\d,]*(?:\\.\\d+)?%?");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");

    private final FinancialMathTools mathTools;

    public ResearchCopilotService(FinancialMathTools mathTools) {
        this.mathTools = mathTools;
    }

    public ResearchResponse research(String prompt) {
        String normalizedPrompt = prompt == null ? "" : prompt.trim();
        if (normalizedPrompt.isBlank()) {
            return needsInput(normalizedPrompt, "Ask a profitability research question and include the relevant numbers.");
        }

        String lower = normalizedPrompt.toLowerCase(Locale.ROOT);
        if (!isProfitabilityIntent(lower)) {
            return unsupported(normalizedPrompt);
        }

        ResearchMetric metric = detectMetric(lower);
        List<Double> values = extractFinancialNumbers(normalizedPrompt);
        List<String> periods = extractPeriods(normalizedPrompt);
        int requiredValues = metric.inputs().size();

        if (values.size() < requiredValues) {
            return missingInputs(normalizedPrompt, metric, values.size());
        }

        List<ResearchMetricResult> metricResults = new ArrayList<>();
        List<CalculationTrace> traces = new ArrayList<>();
        int metricCount = values.size() / requiredValues;

        for (int i = 0; i < metricCount; i++) {
            Map<String, Double> inputs = new LinkedHashMap<>();
            for (int j = 0; j < requiredValues; j++) {
                inputs.put(metric.inputs().get(j), values.get((i * requiredValues) + j));
            }

            double result = calculate(metric, inputs);
            String period = i < periods.size() ? periods.get(i) : "period " + (i + 1);
            List<NumberEntry> inputEntries = numberEntries(inputs);
            metricResults.add(new ResearchMetricResult(
                    metric.label(),
                    period,
                    metric.tool(),
                    result,
                    metric.unit(),
                    inputEntries));
            traces.add(new CalculationTrace(metric.tool(), metric.formula(), inputEntries, result));
        }

        if (metricResults.size() >= 2) {
            ResearchMetricResult first = metricResults.get(0);
            ResearchMetricResult last = metricResults.get(metricResults.size() - 1);
            double change = mathTools.calculatePercentageChange(first.result(), last.result());
            List<NumberEntry> changeInputs = List.of(
                    new NumberEntry("oldValue", first.result()),
                    new NumberEntry("newValue", last.result()));
            metricResults.add(new ResearchMetricResult(
                    "Percentage change in " + metric.label().toLowerCase(Locale.ROOT),
                    first.period() + " to " + last.period(),
                    "calculate-percentage-change",
                    change,
                    "%",
                    changeInputs));
            traces.add(new CalculationTrace(
                    "calculate-percentage-change",
                    "((newValue - oldValue) / oldValue) * 100",
                    changeInputs,
                    change));
        }

        List<ResearchEvidence> evidence = List.of(new ResearchEvidence(
                "prompt",
                "User-supplied research context",
                normalizedPrompt));
        ResearchEvaluation evaluation = evaluate(metricResults, evidence);
        String status = evaluation.warnings().isEmpty() ? "complete" : "partial";

        return new ResearchResponse(
                normalizedPrompt,
                status,
                "profitability_trend_analysis",
                buildMemo(metricResults, evaluation),
                metricResults,
                evidence,
                evaluation,
                traces,
                List.of(),
                nextActions(metricResults));
    }

    private boolean isProfitabilityIntent(String lower) {
        return lower.contains("profit")
                || lower.contains("margin")
                || lower.contains("roe")
                || lower.contains("return on equity")
                || lower.contains("eps")
                || lower.contains("earnings per share");
    }

    private ResearchMetric detectMetric(String lower) {
        if (lower.contains("ebitda margin")) {
            return ResearchMetric.EBITDA_MARGIN;
        }
        if (lower.contains("roe") || lower.contains("return on equity")) {
            return ResearchMetric.ROE;
        }
        if (lower.contains("eps") || lower.contains("earnings per share")) {
            return ResearchMetric.EPS;
        }
        return ResearchMetric.OPERATING_MARGIN;
    }

    private List<Double> extractFinancialNumbers(String prompt) {
        Matcher matcher = NUMBER_PATTERN.matcher(prompt);
        List<Double> numbers = new ArrayList<>();
        while (matcher.find()) {
            String rawToken = matcher.group();
            String token = rawToken
                    .replace("$", "")
                    .replace(",", "")
                    .replace("%", "");
            double value = Double.parseDouble(token);
            if (!isYear(rawToken, value)) {
                numbers.add(value);
            }
        }
        return numbers;
    }

    private boolean isYear(String rawToken, double value) {
        String digitsOnly = rawToken.replaceAll("[^0-9]", "");
        return digitsOnly.length() == 4 && value >= 1900 && value <= 2099;
    }

    private List<String> extractPeriods(String prompt) {
        Matcher matcher = YEAR_PATTERN.matcher(prompt);
        List<String> years = new ArrayList<>();
        while (matcher.find()) {
            years.add(matcher.group());
        }
        return years;
    }

    private ResearchResponse missingInputs(String prompt, ResearchMetric metric, int valueCount) {
        int inputOffset = valueCount % metric.inputs().size();
        List<String> missing = metric.inputs().subList(inputOffset, metric.inputs().size());
        ResearchEvaluation evaluation = new ResearchEvaluation(
                "needs_input",
                List.of("research intent detected", "metric selected"),
                List.of("Missing inputs for " + metric.label() + ": " + String.join(", ", missing)));
        return new ResearchResponse(
                prompt,
                "needs_input",
                "profitability_trend_analysis",
                "I found a profitability research question, but I need more numeric inputs before I can produce an analyst memo.",
                List.of(),
                List.of(new ResearchEvidence("prompt", "User-supplied research context", prompt)),
                evaluation,
                List.of(),
                missing,
                List.of("Provide " + String.join(", ", metric.inputs()) + " for each period being compared."));
    }

    private ResearchResponse needsInput(String prompt, String message) {
        ResearchEvaluation evaluation = new ResearchEvaluation(
                "needs_input",
                List.of(),
                List.of("No research prompt was provided."));
        return new ResearchResponse(
                prompt,
                "needs_input",
                null,
                message,
                List.of(),
                List.of(),
                evaluation,
                List.of(),
                List.of("prompt"),
                List.of("Ask a profitability trend question with metric inputs."));
    }

    private ResearchResponse unsupported(String prompt) {
        ResearchEvaluation evaluation = new ResearchEvaluation(
                "unsupported",
                List.of("prompt received"),
                List.of("This first research slice supports profitability trend analysis only."));
        return new ResearchResponse(
                prompt,
                "unsupported",
                null,
                "This research workflow currently supports profitability trend analysis. Ask about operating margin, EBITDA margin, ROE, or EPS.",
                List.of(),
                List.of(new ResearchEvidence("prompt", "User-supplied research context", prompt)),
                evaluation,
                List.of(),
                List.of("supported profitability metric"),
                List.of("Rephrase the question around profitability trend analysis."));
    }

    private double calculate(ResearchMetric metric, Map<String, Double> inputs) {
        return switch (metric) {
            case OPERATING_MARGIN -> mathTools.calculateOperatingMargin(
                    inputs.get("operatingIncome"), inputs.get("netSales"));
            case EBITDA_MARGIN -> mathTools.calculateEbitdaMargin(
                    inputs.get("ebitda"), inputs.get("netSales"));
            case ROE -> mathTools.calculateReturnOnEquity(
                    inputs.get("netIncome"), inputs.get("shareholderEquity"));
            case EPS -> mathTools.calculateEps(
                    inputs.get("netIncome"), inputs.get("weightedAverageShares"));
        };
    }

    private ResearchEvaluation evaluate(List<ResearchMetricResult> metrics, List<ResearchEvidence> evidence) {
        List<String> passed = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (!metrics.isEmpty()) {
            passed.add("at least one metric was calculated");
        }
        if (metrics.stream().allMatch(metric -> metric.tool() != null && metric.result() != null)) {
            passed.add("all calculations include deterministic tool traces");
        }
        if (!evidence.isEmpty()) {
            passed.add("answer includes traceable evidence");
        }
        if (metrics.stream().anyMatch(metric -> metric.result() == 0.0)) {
            warnings.add("One or more results are zero; verify the source data and denominator values.");
        }

        return new ResearchEvaluation(warnings.isEmpty() ? "passed" : "warning", passed, warnings);
    }

    private String buildMemo(List<ResearchMetricResult> metrics, ResearchEvaluation evaluation) {
        if (metrics.isEmpty()) {
            return "No metrics were calculated.";
        }

        ResearchMetricResult first = metrics.get(0);
        ResearchMetricResult lastComparable = metrics.size() >= 2 ? metrics.get(metrics.size() - 2) : first;
        String direction = lastComparable.result() > first.result()
                ? "improved"
                : lastComparable.result() < first.result() ? "declined" : "was flat";

        StringBuilder memo = new StringBuilder();
        memo.append("Profitability ").append(direction).append(" based on ")
                .append(first.metric().toLowerCase(Locale.ROOT)).append(". ");
        memo.append(first.period()).append(" was ").append(formatResult(first)).append(" and ")
                .append(lastComparable.period()).append(" was ").append(formatResult(lastComparable)).append(".");

        metrics.stream()
                .filter(metric -> metric.metric().startsWith("Percentage change"))
                .findFirst()
                .ifPresent(change -> memo.append(" The calculated change was ")
                        .append(String.format(Locale.ROOT, "%.2f%%", change.result())).append("."));

        if (!evaluation.warnings().isEmpty()) {
            memo.append(" Caveat: ").append(String.join(" ", evaluation.warnings()));
        }
        return memo.toString();
    }

    private String formatResult(ResearchMetricResult metric) {
        if ("%".equals(metric.unit())) {
            return String.format(Locale.ROOT, "%.2f%%", metric.result());
        }
        if ("$".equals(metric.unit())) {
            return String.format(Locale.ROOT, "$%.2f", metric.result());
        }
        return String.format(Locale.ROOT, "%.2f", metric.result());
    }

    private List<String> nextActions(List<ResearchMetricResult> metrics) {
        if (metrics.size() < 2) {
            return List.of("Add another period to produce a trend comparison.");
        }
        return List.of(
                "Validate the extracted figures against source filings.",
                "Add qualitative context from filings or earnings commentary.");
    }

    private List<NumberEntry> numberEntries(Map<String, Double> extractedNumbers) {
        return extractedNumbers.entrySet()
                .stream()
                .map(entry -> new NumberEntry(entry.getKey(), entry.getValue()))
                .toList();
    }

    private enum ResearchMetric {
        OPERATING_MARGIN("Operating margin", "calculate-operating-margin", "Operating Income / Net Sales * 100",
                List.of("operatingIncome", "netSales"), "%"),
        EBITDA_MARGIN("EBITDA margin", "calculate-ebitda-margin", "EBITDA / Net Sales * 100",
                List.of("ebitda", "netSales"), "%"),
        ROE("Return on equity", "calculate-roe", "Net Income / Shareholder Equity * 100",
                List.of("netIncome", "shareholderEquity"), "%"),
        EPS("Earnings per share", "calculate-eps", "Net Income / Weighted Average Shares",
                List.of("netIncome", "weightedAverageShares"), "$");

        private final String label;
        private final String tool;
        private final String formula;
        private final List<String> inputs;
        private final String unit;

        ResearchMetric(String label, String tool, String formula, List<String> inputs, String unit) {
            this.label = label;
            this.tool = tool;
            this.formula = formula;
            this.inputs = inputs;
            this.unit = unit;
        }

        String label() {
            return label;
        }

        String tool() {
            return tool;
        }

        String formula() {
            return formula;
        }

        List<String> inputs() {
            return inputs;
        }

        String unit() {
            return unit;
        }
    }
}

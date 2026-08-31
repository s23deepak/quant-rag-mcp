package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;

import org.springframework.stereotype.Service;

@Service
public class AgentEvaluatorService {

    public AgentEvaluation evaluate(
            AgentPlan plan,
            List<SyntheticFilingEvidence> evidence,
            List<ExtractedFinancialValue> extractedValues,
            List<AgentMetricResult> metrics,
            List<CalculationTrace> calculationTrace) {

        List<String> checksPassed = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if ("unsupported".equals(plan.status())) {
            warnings.addAll(plan.warnings());
            return new AgentEvaluation("failed", checksPassed, warnings);
        }

        if (!plan.steps().isEmpty()) {
            checksPassed.add("plan created");
        }
        if (!evidence.isEmpty()) {
            checksPassed.add("evidence retrieved");
            if (evidence.stream().allMatch(item -> item.sourceType() != null && item.provider() != null)) {
                checksPassed.add("evidence has source labels");
            }
            warnings.addAll(missingYearWarnings(plan, evidence));
        } else {
            warnings.add("No evidence was retrieved.");
        }
        if (extractedValues.stream().anyMatch(value -> "missing".equals(value.status()))) {
            warnings.add("One or more requested values were missing.");
        } else if (!extractedValues.isEmpty()) {
            checksPassed.add("financial values extracted");
        }
        if (!metrics.isEmpty() && !calculationTrace.isEmpty()) {
            checksPassed.add("deterministic calculations completed");
        } else {
            warnings.add("No deterministic calculation trace was produced.");
        }
        if (metrics.stream().allMatch(metric -> metric.tool() != null && !metric.tool().isBlank())) {
            checksPassed.add("metrics are tied to tool names");
        }
        if ("external-fundamentals".equals(plan.dataSource())
                && evidence.stream().anyMatch(item -> item.currency() == null || item.currency().isBlank())) {
            warnings.add("One or more external fundamentals rows did not include reported currency.");
        }

        String status = warnings.isEmpty() ? "passed" : "warning";
        return new AgentEvaluation(status, checksPassed, warnings);
    }

    private List<String> missingYearWarnings(AgentPlan plan, List<SyntheticFilingEvidence> evidence) {
        if (plan.startYear() == null || plan.endYear() == null || plan.tickers().isEmpty()) {
            return List.of();
        }
        List<String> warnings = new ArrayList<>();
        for (String ticker : plan.tickers()) {
            Set<Integer> years = evidence.stream()
                    .filter(item -> item.ticker().equalsIgnoreCase(ticker))
                    .map(SyntheticFilingEvidence::fiscalYear)
                    .collect(Collectors.toSet());
            List<Integer> missingYears = new ArrayList<>();
            for (int year = plan.startYear(); year <= plan.endYear(); year++) {
                if (!years.contains(year)) {
                    missingYears.add(year);
                }
            }
            if (!missingYears.isEmpty()) {
                warnings.add(ticker + " is missing fundamentals evidence for "
                        + missingYears.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ".");
            }
        }
        return warnings;
    }
}

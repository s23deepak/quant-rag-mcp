package com.example.finqa.analysis;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

import com.example.finqa.synthetic.SyntheticFilingRepository;

import org.springframework.stereotype.Service;

@Service
public class AgentResponseComposer {

    private final SyntheticFilingRepository repository;

    public AgentResponseComposer(SyntheticFilingRepository repository) {
        this.repository = repository;
    }

    public String compose(AgentPlan plan, List<AgentMetricResult> metrics, AgentEvaluation evaluation) {
        if ("unsupported".equals(plan.status())) {
            return String.join(" ", plan.warnings());
        }
        if (metrics.isEmpty()) {
            String source = "external-fundamentals".equals(plan.dataSource())
                    ? "external fundamentals"
                    : "the available synthetic filings";
            String answer = "I could not calculate the requested "
                    + metricLabel(plan)
                    + " from "
                    + source
                    + ".";
            if (!evaluation.warnings().isEmpty()) {
                answer += " Caveat: " + String.join(" ", evaluation.warnings());
            }
            return answer;
        }

        if (AgentCapabilityRegistry.VALUATION_COMPARISON.equals(plan.intent())) {
            return composeValuationComparison(metrics, evaluation);
        }

        List<AgentMetricResult> trendMetrics = metrics.stream()
                .filter(metric -> "Percentage change in operating margin".equals(metric.metric()))
                .sorted(Comparator.comparing(AgentMetricResult::ticker))
                .toList();

        if (trendMetrics.size() > 1) {
            Optional<AgentMetricResult> best = trendMetrics.stream()
                    .max(Comparator.comparing(AgentMetricResult::result));
            String comparison = trendMetrics.stream()
                    .map(metric -> metric.ticker() + " changed " + format(metric.result()) + "%")
                    .collect(Collectors.joining("; "));
            return best.map(metric -> companyName(metric)
                            + " improved operating margin the most. " + comparison + ".")
                    .orElse(comparison + ".");
        }
        if (plan.tickers().size() > 1) {
            String available = metrics.stream()
                    .filter(metric -> "Operating margin".equals(metric.metric()))
                    .sorted(Comparator
                            .comparing(AgentMetricResult::ticker)
                            .thenComparing(AgentMetricResult::period))
                    .map(metric -> metric.ticker() + " " + metric.period() + "=" + format(metric.result()) + "%")
                    .collect(Collectors.joining("; "));
            String answer = "I could not compare full operating margin improvement for every company in the requested range.";
            if (!available.isBlank()) {
                answer += " Available margins: " + available + ".";
            }
            if (!evaluation.warnings().isEmpty()) {
                answer += " Caveat: " + String.join(" ", evaluation.warnings());
            }
            return answer;
        }

        AgentMetricResult first = metrics.stream()
                .filter(metric -> "Operating margin".equals(metric.metric()))
                .min(Comparator.comparing(AgentMetricResult::period))
                .orElse(metrics.get(0));
        AgentMetricResult last = metrics.stream()
                .filter(metric -> "Operating margin".equals(metric.metric()))
                .max(Comparator.comparing(AgentMetricResult::period))
                .orElse(first);
        Optional<AgentMetricResult> change = trendMetrics.stream().findFirst();
        String direction = last.result() > first.result()
                ? "improved"
                : last.result() < first.result() ? "declined" : "was flat";
        String answer = companyName(first)
                + " profitability " + direction
                + " based on operating margin"
                + sourcePhrase(plan) + ". "
                + first.period() + " was " + format(first.result()) + "% and "
                + last.period() + " was " + format(last.result()) + "%.";
        if (change.isPresent()) {
            answer += " The calculated change was " + format(change.get().result()) + "%.";
        }
        if (!"passed".equals(evaluation.status())) {
            answer += " Caveat: " + String.join(" ", evaluation.warnings());
        }
        return answer;
    }

    private String format(Double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private String composeValuationComparison(List<AgentMetricResult> metrics, AgentEvaluation evaluation) {
        List<AgentMetricResult> peMetrics = metrics.stream()
                .filter(metric -> "P/E ratio".equals(metric.metric()))
                .sorted(Comparator.comparing(AgentMetricResult::ticker))
                .toList();
        if (peMetrics.isEmpty()) {
            String answer = "I could not calculate P/E ratio from the available evidence.";
            if (!evaluation.warnings().isEmpty()) {
                answer += " Caveat: " + String.join(" ", evaluation.warnings());
            }
            return answer;
        }
        if (peMetrics.size() > 1) {
            Optional<AgentMetricResult> lowest = peMetrics.stream()
                    .min(Comparator.comparing(AgentMetricResult::result));
            String comparison = peMetrics.stream()
                    .map(metric -> metric.ticker() + " P/E " + format(metric.result()) + "x")
                    .collect(Collectors.joining("; "));
            String answer = lowest.map(metric -> companyName(metric)
                            + " has the lower P/E ratio. " + comparison + ".")
                    .orElse(comparison + ".");
            if (!"passed".equals(evaluation.status())) {
                answer += " Caveat: " + String.join(" ", evaluation.warnings());
            }
            return answer;
        }
        AgentMetricResult metric = peMetrics.get(0);
        String answer = companyName(metric)
                + " P/E ratio is "
                + format(metric.result())
                + "x based on latest market price and "
                + metric.period()
                + ".";
        if (!"passed".equals(evaluation.status())) {
            answer += " Caveat: " + String.join(" ", evaluation.warnings());
        }
        return answer;
    }

    private String metricLabel(AgentPlan plan) {
        if (AgentCapabilityRegistry.VALUATION_COMPARISON.equals(plan.intent())) {
            return "valuation comparison";
        }
        return "profitability trend";
    }

    private String companyName(AgentMetricResult metric) {
        if (metric.company() != null && !metric.company().isBlank()) {
            return metric.company();
        }
        return repository.companyForTicker(metric.ticker());
    }

    private String sourcePhrase(AgentPlan plan) {
        return "external-fundamentals".equals(plan.dataSource())
                ? " from external fundamentals"
                : "";
    }
}

package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.example.finqa.external.CompanySymbolMatch;
import com.example.finqa.external.CompanySymbolResolver;
import com.example.finqa.synthetic.SyntheticFilingRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class PlannerService {

    private static final List<String> OPERATING_MARGIN_FIELDS = List.of("operatingIncome", "netSales");
    private static final List<String> EXTERNAL_OPERATING_MARGIN_FIELDS = List.of("operatingIncome", "revenue");

    private final SyntheticFilingRepository repository;
    private final CompanySymbolResolver symbolResolver;
    private final AgentPromptPlanner promptPlanner;
    private final AgentCapabilityRegistry capabilityRegistry;

    @Autowired
    public PlannerService(
            SyntheticFilingRepository repository,
            CompanySymbolResolver symbolResolver,
            ObjectProvider<AgentPromptPlanner> promptPlannerProvider,
            AgentCapabilityRegistry capabilityRegistry) {
        this.repository = repository;
        this.symbolResolver = symbolResolver;
        this.promptPlanner = promptPlannerProvider.getIfAvailable();
        this.capabilityRegistry = capabilityRegistry;
    }

    public PlannerService(SyntheticFilingRepository repository, CompanySymbolResolver symbolResolver) {
        this(repository, symbolResolver, (AgentPromptPlanner) null, new AgentCapabilityRegistry());
    }

    PlannerService(
            SyntheticFilingRepository repository,
            CompanySymbolResolver symbolResolver,
            AgentPromptPlanner promptPlanner) {
        this(repository, symbolResolver, promptPlanner, new AgentCapabilityRegistry());
    }

    PlannerService(
            SyntheticFilingRepository repository,
            CompanySymbolResolver symbolResolver,
            AgentPromptPlanner promptPlanner,
            AgentCapabilityRegistry capabilityRegistry) {
        this.repository = repository;
        this.symbolResolver = symbolResolver;
        this.promptPlanner = promptPlanner;
        this.capabilityRegistry = capabilityRegistry;
    }

    public PlannerService(SyntheticFilingRepository repository) {
        this.repository = repository;
        this.symbolResolver = null;
        this.promptPlanner = null;
        this.capabilityRegistry = new AgentCapabilityRegistry();
    }

    public AgentPlan plan(String message, AgentSession session) {
        return plan(message, session, Map.of());
    }

    public AgentPlan plan(
            String message,
            AgentSession session,
            Map<String, CompanySymbolMatch> routeSymbolMatches) {
        String prompt = message == null ? "" : message.trim();
        String lower = prompt.toLowerCase(Locale.ROOT);
        Set<String> mentionedTickers = repository.inferTickers(prompt);
        if (prompt.isBlank()) {
            return unsupported("No user message was provided.");
        }
        AgentPlan llmPlan = planWithLlm(prompt, session, routeSymbolMatches);
        if (llmPlan != null) {
            return llmPlan;
        }

        LinkedHashSet<String> tickers = new LinkedHashSet<>();
        boolean explicitComparison = FinancialPromptParser.isComparisonPrompt(prompt);
        boolean reusePriorCompanies = lower.contains("which company")
                || (explicitComparison && (lower.contains("that")
                || lower.contains("this")
                || lower.contains("it")
                || lower.contains("previous")
                || lower.contains("prior")));
        boolean contextualCompanyFollowUp = hasPriorProfitabilityContext(session)
                && hasRouteSymbolLookup(routeSymbolMatches);

        Optional<AgentPlan> externalPlan = externalFundamentalsPlan(
                prompt, mentionedTickers, reusePriorCompanies, session, routeSymbolMatches);
        if (externalPlan.isPresent()) {
            return externalPlan.get();
        }

        if (!FinancialPromptParser.isAgentAnalysisIntent(prompt)
                && !(isCompanyOnlyFollowUp(mentionedTickers, session)
                || isExternalSymbolFollowUp(routeSymbolMatches, session)
                || contextualCompanyFollowUp)) {
            return unsupported("This first agent slice supports profitability trend analysis only.");
        }

        if (mentionedTickers.isEmpty() && mentionsUnsupportedComparisonTarget(prompt)) {
            return unsupported("That company is not in the synthetic filing dataset. Try Acme, BetaRetail, Northwind, or Google.");
        }
        if (mentionedTickers.isEmpty()) {
            Optional<String> unsupportedCompany = unsupportedCompanyProfitabilityTarget(prompt);
            if (unsupportedCompany.isPresent()) {
                return unsupported(unsupportedCompany.get()
                        + " is not in the synthetic filing dataset. Try Acme, BetaRetail, Northwind, or Google.");
            }
        }

        if (reusePriorCompanies) {
            tickers.addAll(session.latestTickers());
        }
        mentionedTickers.stream()
                .map(String::toUpperCase)
                .forEach(tickers::add);
        if (tickers.isEmpty()) {
            return unsupported("No supported synthetic company was found. Try Acme, BetaRetail, Northwind, or Google.");
        }

        YearWindow years = detectYears(prompt, session);
        List<AgentPlanStep> steps = new ArrayList<>();
        for (String ticker : tickers) {
            steps.add(new AgentPlanStep(
                    "retrieve-" + ticker,
                    "retrieve",
                    "Retrieve synthetic annual filing context for " + ticker + ".",
                    session.hasEvidenceFor(ticker, years.startYear(), years.endYear()) ? "reused" : "pending"));
            steps.add(new AgentPlanStep(
                    "extract-" + ticker,
                    "extract",
                    "Extract operating income and net sales for " + ticker + ".",
                    session.hasValuesFor(ticker, years.startYear(), years.endYear(), OPERATING_MARGIN_FIELDS)
                            ? "reused"
                            : "pending"));
            steps.add(new AgentPlanStep(
                    "calculate-" + ticker,
                    "calculate",
                    "Calculate operating margin and trend for " + ticker + ".",
                    session.hasOperatingMarginsFor(ticker, years.startYear(), years.endYear())
                            ? "reused"
                            : "pending"));
        }
        if (tickers.size() > 1 || lower.contains("which company")) {
            steps.add(new AgentPlanStep(
                    "compare-companies",
                    "compare",
                    "Compare operating margin trends across companies.",
                    "pending"));
        }
        steps.add(new AgentPlanStep("evaluate", "evaluate", "Evaluate traceability and completeness.", "pending"));
        steps.add(new AgentPlanStep("compose-answer", "compose", "Compose analyst response.", "pending"));

        return new AgentPlan(
                "ready",
                "profitability_trend_analysis",
                List.copyOf(tickers),
                years.startYear(),
                years.endYear(),
                "operating_margin",
                OPERATING_MARGIN_FIELDS,
                steps,
                List.of());
    }

    private Optional<AgentPlan> externalFundamentalsPlan(
            String prompt,
            Set<String> mentionedSyntheticTickers,
            boolean reusePriorCompanies,
            AgentSession session,
            Map<String, CompanySymbolMatch> routeSymbolMatches) {

        if (symbolResolver == null || !mentionedSyntheticTickers.isEmpty()) {
            return Optional.empty();
        }

        Optional<String> target = comparisonTarget(prompt)
                .or(() -> profitabilityTarget(prompt));
        CompanySymbolMatch routeMatch = target
                .map(value -> routeSymbolMatches == null ? null : routeSymbolMatches.get(normalizeSymbolQuery(value)))
                .orElseGet(() -> singleRouteMatch(routeSymbolMatches).orElse(null));
        if (target.isEmpty() && routeMatch == null) {
            return Optional.empty();
        }

        YearWindow years = detectYears(prompt, session);
        CompanySymbolMatch match = routeMatch;
        boolean resolvedByRouteTool = match != null;
        if (match == null) {
            match = symbolResolver.resolve(target.get());
        }
        if ("ambiguous".equals(match.status())) {
            return Optional.of(unsupportedExternal(match.message(), years));
        }
        if (!match.resolved()) {
            return Optional.of(unsupportedExternal(match.message(), years));
        }

        LinkedHashSet<String> tickers = new LinkedHashSet<>();
        Map<String, String> companyByTicker = new LinkedHashMap<>();
        Set<String> preResolvedTickers = new LinkedHashSet<>();
        if (reusePriorCompanies) {
            tickers.addAll(session.latestTickers());
        }
        if (isComparisonPrompt(prompt)) {
            for (CompanySymbolMatch resolvedRouteMatch : resolvedRouteMatches(routeSymbolMatches)) {
                String ticker = resolvedRouteMatch.symbol().toUpperCase(Locale.ROOT);
                tickers.add(ticker);
                preResolvedTickers.add(ticker);
                companyByTicker.put(ticker, resolvedRouteMatch.company());
            }
        }
        String resolvedTicker = match.symbol().toUpperCase(Locale.ROOT);
        tickers.add(resolvedTicker);
        if (resolvedByRouteTool) {
            preResolvedTickers.add(resolvedTicker);
        }
        companyByTicker.put(resolvedTicker, match.company());
        List<AgentPlanStep> steps = new ArrayList<>();
        for (String ticker : tickers) {
            steps.add(new AgentPlanStep(
                    "resolve-" + ticker,
                    "resolve",
                    "Resolve company name or ticker for " + ticker + ".",
                    preResolvedTickers.contains(ticker) ? "reused" : "pending"));
            steps.add(new AgentPlanStep(
                    "retrieve-" + ticker,
                    "retrieve",
                    "Retrieve annual income statement rows for " + ticker + ".",
                    session.hasEvidenceFor(ticker, years.startYear(), years.endYear()) ? "reused" : "pending"));
            steps.add(new AgentPlanStep(
                    "extract-" + ticker,
                    "extract",
                    "Extract operating income and revenue for " + ticker + ".",
                    session.hasValuesFor(ticker, years.startYear(), years.endYear(), EXTERNAL_OPERATING_MARGIN_FIELDS)
                            ? "reused"
                            : "pending"));
            steps.add(new AgentPlanStep(
                    "calculate-" + ticker,
                    "calculate",
                    "Calculate operating margin and trend for " + ticker + ".",
                    session.hasOperatingMarginsFor(ticker, years.startYear(), years.endYear())
                            ? "reused"
                            : "pending"));
        }
        if (tickers.size() > 1) {
            steps.add(new AgentPlanStep(
                    "compare-companies",
                    "compare",
                    "Compare operating margin trends across companies.",
                    "pending"));
        }
        steps.add(new AgentPlanStep("evaluate", "evaluate", "Evaluate traceability and completeness.", "pending"));
        steps.add(new AgentPlanStep("compose-answer", "compose", "Compose analyst response.", "pending"));

        return Optional.of(new AgentPlan(
                "ready",
                "profitability_trend_analysis",
                List.copyOf(tickers),
                years.startYear(),
                years.endYear(),
                "operating_margin",
                EXTERNAL_OPERATING_MARGIN_FIELDS,
                steps,
                List.of(),
                "external-fundamentals",
                companyByTicker));
    }

    private AgentPlan planWithLlm(
            String prompt,
            AgentSession session,
            Map<String, CompanySymbolMatch> routeSymbolMatches) {
        if (promptPlanner == null) {
            return null;
        }
        AgentPromptPlan llmPlan = promptPlanner.plan(prompt, session);
        if (llmPlan == null || "unavailable".equalsIgnoreCase(llmPlan.status())) {
            return null;
        }
        String workflow = normalizeWorkflow(llmPlan.intent());
        String metric = normalizeMetric(llmPlan.metric(), workflow);
        if (!llmPlan.supported() || !capabilityRegistry.supports(workflow, metric)) {
            return unsupported(llmPlan.reason() == null || llmPlan.reason().isBlank()
                    ? "requested metric is not supported"
                    : llmPlan.reason());
        }

        YearWindow years = yearsFromLlmPlan(llmPlan, session);
        if (AgentCapabilityRegistry.VALUATION_COMPARISON.equals(workflow)) {
            years = new YearWindow(years.endYear(), years.endYear());
        }
        LinkedHashSet<String> tickers = new LinkedHashSet<>();
        Map<String, String> companyByTicker = new LinkedHashMap<>();
        Set<String> preResolvedTickers = new LinkedHashSet<>();

        if (llmPlan.reusePriorCompanies()) {
            tickers.addAll(session.latestTickers());
        }

        List<String> companies = llmPlan.companies().isEmpty()
                ? resolvedRouteMatches(routeSymbolMatches).stream().map(CompanySymbolMatch::company).toList()
                : llmPlan.companies();
        if (companies.isEmpty() && tickers.isEmpty()) {
            return unsupported("No company was found for the profitability trend analysis.");
        }

        boolean external = AgentCapabilityRegistry.VALUATION_COMPARISON.equals(workflow);
        for (String company : companies) {
            Set<String> syntheticTickers = repository.inferTickers(company);
            if (!syntheticTickers.isEmpty()) {
                syntheticTickers.stream().map(String::toUpperCase).forEach(tickers::add);
                continue;
            }
            if (symbolResolver == null) {
                return unsupported(company
                        + " is not in the synthetic filing dataset. Try Acme, BetaRetail, Northwind, or Google.");
            }
            CompanySymbolMatch match = routeSymbolMatches == null
                    ? null
                    : routeSymbolMatches.get(normalizeSymbolQuery(company));
            if (match == null) {
                match = symbolResolver.resolve(company);
            }
            if ("ambiguous".equals(match.status())) {
                return unsupportedExternal(match.message(), years);
            }
            if (!match.resolved()) {
                return unsupportedExternal(match.message(), years);
            }
            String ticker = match.symbol().toUpperCase(Locale.ROOT);
            tickers.add(ticker);
            companyByTicker.put(ticker, match.company());
            preResolvedTickers.add(ticker);
            external = true;
        }

        if (tickers.isEmpty()) {
            return unsupported("No supported company was found for profitability trend analysis.");
        }
        if (AgentCapabilityRegistry.VALUATION_COMPARISON.equals(workflow)) {
            return valuationPlanFromTickers(tickers, companyByTicker, preResolvedTickers, years);
        }
        if (external) {
            return externalProfitabilityPlanFromTickers(tickers, companyByTicker, preResolvedTickers, years);
        }
        return syntheticPlanFromTickers(tickers, years, llmPlan.comparison());
    }

    private AgentPlan syntheticPlanFromTickers(LinkedHashSet<String> tickers, YearWindow years, boolean comparison) {
        List<AgentPlanStep> steps = new ArrayList<>();
        for (String ticker : tickers) {
            steps.add(new AgentPlanStep("retrieve-" + ticker, "retrieve",
                    "Retrieve synthetic annual filing context for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("extract-" + ticker, "extract",
                    "Extract operating income and net sales for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("calculate-" + ticker, "calculate",
                    "Calculate operating margin and trend for " + ticker + ".", "pending"));
        }
        if (comparison || tickers.size() > 1) {
            steps.add(new AgentPlanStep("compare-companies", "compare",
                    "Compare operating margin trends across companies.", "pending"));
        }
        steps.add(new AgentPlanStep("evaluate", "evaluate", "Evaluate traceability and completeness.", "pending"));
        steps.add(new AgentPlanStep("compose-answer", "compose", "Compose analyst response.", "pending"));
        return new AgentPlan("ready", "profitability_trend_analysis", List.copyOf(tickers),
                years.startYear(), years.endYear(), "operating_margin", OPERATING_MARGIN_FIELDS, steps, List.of());
    }

    private AgentPlan externalProfitabilityPlanFromTickers(
            LinkedHashSet<String> tickers,
            Map<String, String> companyByTicker,
            Set<String> preResolvedTickers,
            YearWindow years) {
        List<AgentPlanStep> steps = new ArrayList<>();
        for (String ticker : tickers) {
            steps.add(new AgentPlanStep("resolve-" + ticker, "resolve",
                    "Resolve company name or ticker for " + ticker + ".",
                    preResolvedTickers.contains(ticker) ? "reused" : "pending"));
            steps.add(new AgentPlanStep("retrieve-" + ticker, "retrieve",
                    "Retrieve annual income statement rows for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("extract-" + ticker, "extract",
                    "Extract operating income and revenue for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("calculate-" + ticker, "calculate",
                    "Calculate operating margin and trend for " + ticker + ".", "pending"));
        }
        if (tickers.size() > 1) {
            steps.add(new AgentPlanStep("compare-companies", "compare",
                    "Compare operating margin trends across companies.", "pending"));
        }
        steps.add(new AgentPlanStep("evaluate", "evaluate", "Evaluate traceability and completeness.", "pending"));
        steps.add(new AgentPlanStep("compose-answer", "compose", "Compose analyst response.", "pending"));
        return new AgentPlan("ready", "profitability_trend_analysis", List.copyOf(tickers),
                years.startYear(), years.endYear(), "operating_margin", EXTERNAL_OPERATING_MARGIN_FIELDS,
                steps, List.of(), "external-fundamentals", companyByTicker);
    }

    private AgentPlan valuationPlanFromTickers(
            LinkedHashSet<String> tickers,
            Map<String, String> companyByTicker,
            Set<String> preResolvedTickers,
            YearWindow years) {
        List<AgentPlanStep> steps = new ArrayList<>();
        for (String ticker : tickers) {
            steps.add(new AgentPlanStep("resolve-" + ticker, "resolve",
                    "Resolve company name or ticker for " + ticker + ".",
                    preResolvedTickers.contains(ticker) ? "reused" : "pending"));
            steps.add(new AgentPlanStep("quote-" + ticker, "quote",
                    "Retrieve latest available market quote for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("retrieve-" + ticker, "retrieve",
                    "Retrieve annual income statement rows for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("extract-" + ticker, "extract",
                    "Extract EPS for " + ticker + ".", "pending"));
            steps.add(new AgentPlanStep("calculate-" + ticker, "calculate",
                    "Calculate P/E ratio for " + ticker + ".", "pending"));
        }
        if (tickers.size() > 1) {
            steps.add(new AgentPlanStep("compare-companies", "compare",
                    "Compare valuation metrics across companies.", "pending"));
        }
        steps.add(new AgentPlanStep("evaluate", "evaluate", "Evaluate traceability and completeness.", "pending"));
        steps.add(new AgentPlanStep("compose-answer", "compose", "Compose analyst response.", "pending"));
        return new AgentPlan("ready", AgentCapabilityRegistry.VALUATION_COMPARISON, List.copyOf(tickers),
                years.startYear(), years.endYear(), AgentCapabilityRegistry.PE_RATIO, List.of("eps"),
                steps, List.of(), "external-fundamentals", companyByTicker);
    }

    private YearWindow yearsFromLlmPlan(AgentPromptPlan llmPlan, AgentSession session) {
        if (llmPlan.startYear() != null && llmPlan.endYear() != null) {
            return new YearWindow(
                    Math.min(llmPlan.startYear(), llmPlan.endYear()),
                    Math.max(llmPlan.startYear(), llmPlan.endYear()));
        }
        if (!session.knownYears().isEmpty()) {
            List<Integer> knownYears = session.knownYears();
            return new YearWindow(knownYears.get(0), knownYears.get(knownYears.size() - 1));
        }
        return new YearWindow(2021, 2023);
    }

    private String normalizeWorkflow(String workflow) {
        return workflow == null ? "" : workflow.trim().toLowerCase(Locale.ROOT).replace("-", "_");
    }

    private String normalizeMetric(String metric, String workflow) {
        if (metric == null || metric.isBlank()) {
            if (AgentCapabilityRegistry.VALUATION_COMPARISON.equals(workflow)) {
                return AgentCapabilityRegistry.PE_RATIO;
            }
            return AgentCapabilityRegistry.OPERATING_MARGIN;
        }
        return metric.trim().toLowerCase(Locale.ROOT).replace("-", "_");
    }

    private boolean isCompanyOnlyFollowUp(Set<String> mentionedTickers, AgentSession session) {
        return !mentionedTickers.isEmpty()
                && !session.knownTickers().isEmpty()
                && !session.knownYears().isEmpty();
    }

    private boolean isExternalSymbolFollowUp(
            Map<String, CompanySymbolMatch> routeSymbolMatches,
            AgentSession session) {
        return routeSymbolMatches != null
                && routeSymbolMatches.values().stream().anyMatch(CompanySymbolMatch::resolved)
                && !session.knownYears().isEmpty();
    }

    private boolean hasPriorProfitabilityContext(AgentSession session) {
        return session != null
                && !session.knownTickers().isEmpty()
                && !session.knownYears().isEmpty();
    }

    private boolean hasRouteSymbolLookup(Map<String, CompanySymbolMatch> routeSymbolMatches) {
        return routeSymbolMatches != null && !routeSymbolMatches.isEmpty();
    }

    private boolean mentionsUnsupportedComparisonTarget(String prompt) {
        return FinancialPromptParser.comparisonTarget(prompt)
                .filter(target -> !repository.mentionsKnownCompany(target))
                .isPresent();
    }

    private Optional<String> unsupportedCompanyProfitabilityTarget(String prompt) {
        return FinancialPromptParser.companyProfitabilityTarget(prompt)
                .filter(target -> !repository.mentionsKnownCompany(target));
    }

    private Optional<String> profitabilityTarget(String prompt) {
        return FinancialPromptParser.companyProfitabilityTarget(prompt);
    }

    private Optional<String> comparisonTarget(String prompt) {
        return FinancialPromptParser.comparisonTarget(prompt);
    }

    private String normalizeSymbolQuery(String query) {
        return query == null ? "" : query.toLowerCase(Locale.ROOT).replace(".", "").trim();
    }

    private Optional<CompanySymbolMatch> singleRouteMatch(Map<String, CompanySymbolMatch> routeSymbolMatches) {
        if (routeSymbolMatches == null) {
            return Optional.empty();
        }
        List<CompanySymbolMatch> matches = routeSymbolMatches.values().stream().toList();
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    private List<CompanySymbolMatch> resolvedRouteMatches(Map<String, CompanySymbolMatch> routeSymbolMatches) {
        if (routeSymbolMatches == null) {
            return List.of();
        }
        return routeSymbolMatches.values().stream()
                .filter(CompanySymbolMatch::resolved)
                .toList();
    }

    private boolean isComparisonPrompt(String prompt) {
        return FinancialPromptParser.isComparisonPrompt(prompt);
    }

    private AgentPlan unsupported(String warning) {
        return new AgentPlan(
                "unsupported",
                null,
                List.of(),
                null,
                null,
                null,
                List.of(),
                List.of(new AgentPlanStep("unsupported", "unsupported", warning, "blocked")),
                List.of(warning));
    }

    private AgentPlan unsupportedExternal(String warning) {
        return unsupportedExternal(warning, null);
    }

    private AgentPlan unsupportedExternal(String warning, YearWindow years) {
        return new AgentPlan(
                "unsupported",
                "profitability_trend_analysis",
                List.of(),
                years == null ? null : years.startYear(),
                years == null ? null : years.endYear(),
                "operating_margin",
                EXTERNAL_OPERATING_MARGIN_FIELDS,
                List.of(new AgentPlanStep("unsupported", "unsupported", warning, "blocked")),
                List.of(warning),
                "external-fundamentals");
    }

    private YearWindow detectYears(String prompt, AgentSession session) {
        Set<Integer> years = new LinkedHashSet<>(FinancialPromptParser.years(prompt));
        if (years.size() >= 2) {
            return new YearWindow(years.stream().min(Integer::compareTo).orElse(2021),
                    years.stream().max(Integer::compareTo).orElse(2023));
        }
        if (years.size() == 1) {
            int year = years.iterator().next();
            return new YearWindow(year, year);
        }
        if (!session.knownYears().isEmpty()) {
            List<Integer> knownYears = session.knownYears();
            return new YearWindow(knownYears.get(0), knownYears.get(knownYears.size() - 1));
        }
        return new YearWindow(2021, 2023);
    }

    private record YearWindow(Integer startYear, Integer endYear) {
    }
}

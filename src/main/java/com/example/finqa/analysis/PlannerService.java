package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.finqa.external.CompanySymbolMatch;
import com.example.finqa.external.CompanySymbolResolver;
import com.example.finqa.synthetic.SyntheticFilingRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class PlannerService {

    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(20\\d{2}|19\\d{2})\\b");
    private static final Pattern COMPARE_WITH_PATTERN = Pattern.compile(
            "\\b(?:with|against|to)\\s+([A-Za-z][A-Za-z]*(?:\\s+[A-Za-z][A-Za-z]*)?)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPANY_PROFITABILITY_PATTERN = Pattern.compile(
            "\\b(?:analyze|research|evaluate)\\s+([A-Za-z][A-Za-z0-9&.'-]*(?:\\s+[A-Za-z][A-Za-z0-9&.'-]*){0,4})\\s+profitability\\b",
            Pattern.CASE_INSENSITIVE);
    private static final List<String> OPERATING_MARGIN_FIELDS = List.of("operatingIncome", "netSales");
    private static final List<String> EXTERNAL_OPERATING_MARGIN_FIELDS = List.of("operatingIncome", "revenue");

    private final SyntheticFilingRepository repository;
    private final CompanySymbolResolver symbolResolver;

    @Autowired
    public PlannerService(SyntheticFilingRepository repository, CompanySymbolResolver symbolResolver) {
        this.repository = repository;
        this.symbolResolver = symbolResolver;
    }

    public PlannerService(SyntheticFilingRepository repository) {
        this.repository = repository;
        this.symbolResolver = null;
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
        if (!isProfitabilityIntent(lower)
                && !(isCompanyOnlyFollowUp(mentionedTickers, session)
                || isExternalSymbolFollowUp(routeSymbolMatches, session))) {
            return unsupported("This first agent slice supports profitability trend analysis only.");
        }

        LinkedHashSet<String> tickers = new LinkedHashSet<>();
        boolean explicitComparison = lower.contains("compare")
                || lower.contains("against")
                || lower.contains(" versus ")
                || lower.contains(" vs ");
        boolean reusePriorCompanies = lower.contains("which company")
                || (explicitComparison && (lower.contains("that")
                || lower.contains("this")
                || lower.contains("it")
                || lower.contains("previous")
                || lower.contains("prior")));

        Optional<AgentPlan> externalPlan = externalFundamentalsPlan(
                prompt, mentionedTickers, reusePriorCompanies, session, routeSymbolMatches);
        if (externalPlan.isPresent()) {
            return externalPlan.get();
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
                .orElseGet(() -> singleResolvedRouteMatch(routeSymbolMatches).orElse(null));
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
        if (reusePriorCompanies) {
            tickers.addAll(session.latestTickers());
        }
        String resolvedTicker = match.symbol().toUpperCase(Locale.ROOT);
        tickers.add(resolvedTicker);
        Set<String> preResolvedTickers = resolvedByRouteTool ? Set.of(resolvedTicker) : Set.of();
        Map<String, String> companyByTicker = new LinkedHashMap<>();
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

    private boolean isProfitabilityIntent(String lower) {
        return lower.contains("profit")
                || lower.contains("margin")
                || lower.contains("compare")
                || lower.contains("what about")
                || lower.contains("improved")
                || lower.contains("trend");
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

    private boolean mentionsUnsupportedComparisonTarget(String prompt) {
        Matcher matcher = COMPARE_WITH_PATTERN.matcher(prompt);
        return matcher.find() && !repository.mentionsKnownCompany(matcher.group(1));
    }

    private Optional<String> unsupportedCompanyProfitabilityTarget(String prompt) {
        Matcher matcher = COMPANY_PROFITABILITY_PATTERN.matcher(prompt);
        if (matcher.find() && !repository.mentionsKnownCompany(matcher.group(1))) {
            return Optional.of(matcher.group(1));
        }
        return Optional.empty();
    }

    private Optional<String> profitabilityTarget(String prompt) {
        Matcher matcher = COMPANY_PROFITABILITY_PATTERN.matcher(prompt);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private Optional<String> comparisonTarget(String prompt) {
        Matcher matcher = COMPARE_WITH_PATTERN.matcher(prompt);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private String normalizeSymbolQuery(String query) {
        return query == null ? "" : query.toLowerCase(Locale.ROOT).replace(".", "").trim();
    }

    private Optional<CompanySymbolMatch> singleResolvedRouteMatch(Map<String, CompanySymbolMatch> routeSymbolMatches) {
        if (routeSymbolMatches == null) {
            return Optional.empty();
        }
        List<CompanySymbolMatch> matches = routeSymbolMatches.values().stream()
                .filter(CompanySymbolMatch::resolved)
                .toList();
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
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
        Matcher matcher = YEAR_PATTERN.matcher(prompt);
        Set<Integer> years = new LinkedHashSet<>();
        while (matcher.find()) {
            years.add(Integer.parseInt(matcher.group(1)));
        }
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

package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.example.finqa.external.CompanySymbolMatch;
import com.example.finqa.external.FinancialStatementResult;
import com.example.finqa.external.MarketQuote;
import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;
import com.example.finqa.synthetic.SyntheticFilingRetrievalTool;
import com.example.finqa.synthetic.SyntheticFinancialValueExtractionTool;
import com.example.finqa.tools.CompanySymbolTool;
import com.example.finqa.tools.FinancialStatementTool;
import com.example.finqa.tools.FinancialMathTools;
import com.example.finqa.tools.MarketDataTool;

import org.springframework.stereotype.Service;

@Service
public class AgentOrchestratorService {

    private final AgentSessionService sessionService;
    private final PlannerService plannerService;
    private final SyntheticFilingRetrievalTool retrievalTool;
    private final SyntheticFinancialValueExtractionTool extractionTool;
    private final FinancialStatementTool financialStatementTool;
    private final FinancialStatementEvidenceAdapter financialStatementEvidenceAdapter;
    private final FinancialMathTools mathTools;
    private final MarketDataTool marketDataTool;
    private final CompanySymbolTool companySymbolTool;
    private final AgentEvaluatorService evaluatorService;
    private final AgentResponseComposer responseComposer;

    public AgentOrchestratorService(
            AgentSessionService sessionService,
            PlannerService plannerService,
            SyntheticFilingRetrievalTool retrievalTool,
            SyntheticFinancialValueExtractionTool extractionTool,
            FinancialStatementTool financialStatementTool,
            FinancialStatementEvidenceAdapter financialStatementEvidenceAdapter,
            FinancialMathTools mathTools,
            MarketDataTool marketDataTool,
            CompanySymbolTool companySymbolTool,
            AgentEvaluatorService evaluatorService,
            AgentResponseComposer responseComposer) {
        this.sessionService = sessionService;
        this.plannerService = plannerService;
        this.retrievalTool = retrievalTool;
        this.extractionTool = extractionTool;
        this.financialStatementTool = financialStatementTool;
        this.financialStatementEvidenceAdapter = financialStatementEvidenceAdapter;
        this.mathTools = mathTools;
        this.marketDataTool = marketDataTool;
        this.companySymbolTool = companySymbolTool;
        this.evaluatorService = evaluatorService;
        this.responseComposer = responseComposer;
    }

    public AgentChatResponse chat(String requestedSessionId, String message) {
        return chat(requestedSessionId, message, List.of(), Map.of());
    }

    public AgentChatResponse chat(
            String requestedSessionId,
            String message,
            List<AgentToolCall> routeToolCalls,
            Map<String, CompanySymbolMatch> routeSymbolMatches) {
        AgentSession session = sessionService.getOrCreate(requestedSessionId);
        String userMessage = message == null ? "" : message;
        session.addMessage("user", userMessage);
        sessionService.rememberUserMessage(session.sessionId(), userMessage);

        List<AgentToolCall> preToolCalls = routeToolCalls == null ? List.of() : List.copyOf(routeToolCalls);
        AgentPlan plan = plannerService.plan(message, session, routeSymbolMatches);
        if ("unsupported".equals(plan.status())) {
            session.rememberYears(plan.startYear(), plan.endYear());
            session.addToolCalls(preToolCalls);
            AgentEvaluation evaluation = evaluatorService.evaluate(plan, List.of(), List.of(), List.of(), List.of());
            String answer = responseComposer.compose(plan, List.of(), evaluation);
            session.addMessage("assistant", answer);
            sessionService.rememberAssistantMessage(session.sessionId(), answer);
            session.latestAnswer(answer);
            sessionService.save(session);
            return new AgentChatResponse(
                    session.sessionId(),
                    "unsupported",
                    answer,
                    plan.intent(),
                    plan.steps(),
                    List.of(),
                    List.of(),
                    List.of(),
                    preToolCalls,
                    List.of(),
                    evaluation,
                    plan.warnings());
        }

        List<AgentPlanStep> executedPlan = new ArrayList<>();
        List<AgentToolCall> turnToolCalls = new ArrayList<>(preToolCalls);
        List<CalculationTrace> turnCalculationTrace = new ArrayList<>();
        List<String> turnWarnings = new ArrayList<>();
        session.rememberTickers(plan.tickers());
        session.rememberLatestTickers(plan.tickers());
        session.rememberYears(plan.startYear(), plan.endYear());

        for (AgentPlanStep step : plan.steps()) {
            if ("reused".equals(step.status())) {
                executedPlan.add(step);
                continue;
            }
            switch (step.type()) {
                case "resolve" -> executedPlan.add(executeSymbolResolutionStep(step, turnToolCalls));
                case "quote" -> executedPlan.add(executeQuoteStep(step, session, turnToolCalls, turnWarnings));
                case "retrieve" -> executedPlan.add(executeRetrievalStep(step, plan, session, turnToolCalls, turnWarnings));
                case "extract" -> executedPlan.add(executeExtractionStep(step, plan, session, turnToolCalls));
                case "calculate" -> executedPlan.add(executeCalculationStep(
                        step, plan, session, turnToolCalls, turnCalculationTrace));
                case "compare", "evaluate", "compose" -> executedPlan.add(step.withStatus("complete"));
                default -> executedPlan.add(step.withStatus("blocked"));
            }
        }

        List<SyntheticFilingEvidence> evidence = relevantEvidence(plan, session);
        List<ExtractedFinancialValue> values = relevantValues(plan, session);
        List<AgentMetricResult> metrics = session.metricsFor(plan.tickers(), plan.startYear(), plan.endYear());
        List<CalculationTrace> calculationTrace = session.calculationTrace();
        AgentEvaluation evaluation = evaluatorService.evaluate(plan, evidence, values, metrics, calculationTrace);
        if (!turnWarnings.isEmpty()) {
            List<String> warnings = new ArrayList<>(evaluation.warnings());
            warnings.addAll(turnWarnings);
            evaluation = new AgentEvaluation("warning", evaluation.checksPassed(), List.copyOf(warnings));
        }
        String answer = responseComposer.compose(plan, metrics, evaluation);
        session.addMessage("assistant", answer);
        sessionService.rememberAssistantMessage(session.sessionId(), answer);
        session.latestAnswer(answer);
        session.addToolCalls(turnToolCalls);
        sessionService.save(session);

        return new AgentChatResponse(
                session.sessionId(),
                "failed".equals(evaluation.status()) ? "needs_input" : "complete",
                answer,
                plan.intent(),
                executedPlan,
                evidence,
                values,
                metrics,
                turnToolCalls,
                calculationTrace,
                evaluation,
                List.of());
    }

    private AgentPlanStep executeRetrievalStep(
            AgentPlanStep step,
            AgentPlan plan,
            AgentSession session,
            List<AgentToolCall> turnToolCalls,
            List<String> turnWarnings) {

        String ticker = tickerFromStep(step);
        if (isExternalFundamentals(plan)) {
            return executeFinancialStatementRetrievalStep(step, plan, session, turnToolCalls, turnWarnings, ticker);
        }
        long started = System.nanoTime();
        List<SyntheticFilingEvidence> evidence = retrievalTool.retrieveSyntheticFilingContext(
                ticker + " operating income net sales",
                ticker,
                null,
                plan.startYear(),
                plan.endYear(),
                "annual_report");
        long durationMs = elapsedMs(started);
        session.storeEvidence(evidence);
        turnToolCalls.add(new AgentToolCall(
                "retrieve-synthetic-filing-context",
                Map.of(
                        "ticker", ticker,
                        "startYear", plan.startYear(),
                        "endYear", plan.endYear(),
                        "documentType", "annual_report"),
                Map.of("documents", evidence.stream().map(SyntheticFilingEvidence::docId).toList()),
                evidence.isEmpty() ? "warning" : "complete",
                durationMs));
        return step.withStatus(evidence.isEmpty() ? "blocked" : "complete");
    }

    private AgentPlanStep executeExtractionStep(
            AgentPlanStep step,
            AgentPlan plan,
            AgentSession session,
            List<AgentToolCall> turnToolCalls) {

        String ticker = tickerFromStep(step);
        List<SyntheticFilingEvidence> evidence = session.evidenceFor(ticker, plan.startYear(), plan.endYear());
        long started = System.nanoTime();
        List<ExtractedFinancialValue> values = isExternalFundamentals(plan)
                ? financialStatementEvidenceAdapter.toExtractedValues(evidence, plan.requiredFields())
                : extractionTool.extractFinancialValues(evidence, plan.requiredFields());
        long durationMs = elapsedMs(started);
        session.storeValues(values);
        turnToolCalls.add(new AgentToolCall(
                "extract-financial-values",
                Map.of("ticker", ticker, "fields", plan.requiredFields()),
                Map.of("values", values.size()),
                values.stream().anyMatch(value -> "missing".equals(value.status())) ? "warning" : "complete",
                durationMs));
        return step.withStatus(values.isEmpty() ? "blocked" : "complete");
    }

    private AgentPlanStep executeCalculationStep(
            AgentPlanStep step,
            AgentPlan plan,
            AgentSession session,
            List<AgentToolCall> turnToolCalls,
            List<CalculationTrace> turnCalculationTrace) {

        String ticker = tickerFromStep(step);
        if (AgentCapabilityRegistry.PE_RATIO.equals(plan.metric())) {
            return executePeRatioCalculationStep(step, plan, session, turnToolCalls, turnCalculationTrace, ticker);
        }
        String company = session.evidenceFor(ticker, plan.startYear(), plan.endYear()).stream()
                .findFirst()
                .map(SyntheticFilingEvidence::company)
                .orElse(ticker);
        boolean calculatedAnyYear = false;
        for (int year = plan.startYear(); year <= plan.endYear(); year++) {
            int fiscalYear = year;
            Double operatingIncome = session.findValue(ticker, fiscalYear, "operatingIncome")
                    .map(ExtractedFinancialValue::value)
                    .orElse(null);
            Double revenueInput = session.findValue(ticker, fiscalYear, "netSales")
                    .map(ExtractedFinancialValue::value)
                    .orElseGet(() -> session.findValue(ticker, fiscalYear, "revenue")
                            .map(ExtractedFinancialValue::value)
                            .orElse(null));
            String revenueField = session.findValue(ticker, fiscalYear, "netSales").isPresent() ? "netSales" : "revenue";
            if (operatingIncome == null || revenueInput == null) {
                continue;
            }
            long started = System.nanoTime();
            double margin = mathTools.calculateOperatingMargin(operatingIncome, revenueInput);
            calculatedAnyYear = true;
            long durationMs = elapsedMs(started);
            List<NumberEntry> inputs = List.of(
                    new NumberEntry("operatingIncome", operatingIncome),
                    new NumberEntry(revenueField, revenueInput));
            CalculationTrace trace = new CalculationTrace(
                    "calculate-operating-margin",
                    "(Operating Income / Revenue) * 100",
                    inputs,
                    margin);
            turnCalculationTrace.add(trace);
            session.addCalculationTrace(trace);
            turnToolCalls.add(new AgentToolCall(
                    "calculate-operating-margin",
                    Map.of(
                            "ticker", ticker,
                            "fiscalYear", fiscalYear,
                            "operatingIncome", operatingIncome,
                            revenueField, revenueInput),
                    Map.of("result", margin),
                    "complete",
                    durationMs));
            session.storeMetric(new AgentMetricResult(
                    company,
                    ticker,
                    "Operating margin",
                    String.valueOf(fiscalYear),
                    "calculate-operating-margin",
                    margin,
                    "%",
                    inputs));
        }
        if (!calculatedAnyYear) {
            return step.withStatus("blocked");
        }

        if (plan.startYear() < plan.endYear()) {
            AgentMetricResult first = session.metricsFor(List.of(ticker), plan.startYear(), plan.startYear()).stream()
                    .filter(metric -> "Operating margin".equals(metric.metric()))
                    .findFirst()
                    .orElse(null);
            AgentMetricResult last = session.metricsFor(List.of(ticker), plan.endYear(), plan.endYear()).stream()
                    .filter(metric -> "Operating margin".equals(metric.metric()))
                    .findFirst()
                    .orElse(null);
            if (first != null && last != null) {
                long started = System.nanoTime();
                double change = mathTools.calculatePercentageChange(first.result(), last.result());
                long durationMs = elapsedMs(started);
                List<NumberEntry> changeInputs = List.of(
                        new NumberEntry("oldValue", first.result()),
                        new NumberEntry("newValue", last.result()));
                CalculationTrace trace = new CalculationTrace(
                        "calculate-percentage-change",
                        "((newValue - oldValue) / oldValue) * 100",
                        changeInputs,
                        change);
                turnCalculationTrace.add(trace);
                session.addCalculationTrace(trace);
                turnToolCalls.add(new AgentToolCall(
                        "calculate-percentage-change",
                        Map.of(
                                "ticker", ticker,
                                "startYear", plan.startYear(),
                                "endYear", plan.endYear(),
                                "oldValue", first.result(),
                                "newValue", last.result()),
                        Map.of("result", change),
                        "complete",
                        durationMs));
                session.storeMetric(new AgentMetricResult(
                        company,
                        ticker,
                        "Percentage change in operating margin",
                        plan.startYear() + " to " + plan.endYear(),
                        "calculate-percentage-change",
                        change,
                        "%",
                        changeInputs));
            }
        }
        return step.withStatus("complete");
    }

    private AgentPlanStep executePeRatioCalculationStep(
            AgentPlanStep step,
            AgentPlan plan,
            AgentSession session,
            List<AgentToolCall> turnToolCalls,
            List<CalculationTrace> turnCalculationTrace,
            String ticker) {

        MarketQuote quote = session.quoteFor(ticker).orElse(null);
        Double eps = session.findValue(ticker, plan.endYear(), "eps")
                .map(ExtractedFinancialValue::value)
                .orElse(null);
        if (quote == null || quote.price() == null || !"ok".equals(quote.status()) || eps == null) {
            return step.withStatus("blocked");
        }

        String company = session.evidenceFor(ticker, plan.startYear(), plan.endYear()).stream()
                .findFirst()
                .map(SyntheticFilingEvidence::company)
                .orElse(ticker);
        long started = System.nanoTime();
        double peRatio = mathTools.calculatePeRatio(quote.price(), eps);
        long durationMs = elapsedMs(started);
        List<NumberEntry> inputs = List.of(
                new NumberEntry("marketPricePerShare", quote.price()),
                new NumberEntry("earningsPerShare", eps));
        CalculationTrace trace = new CalculationTrace(
                "calculate-pe-ratio",
                "Market Price per Share / Earnings Per Share",
                inputs,
                peRatio);
        turnCalculationTrace.add(trace);
        session.addCalculationTrace(trace);
        turnToolCalls.add(new AgentToolCall(
                "calculate-pe-ratio",
                Map.of(
                        "ticker", ticker,
                        "marketPricePerShare", quote.price(),
                        "earningsPerShare", eps,
                        "fiscalYear", plan.endYear()),
                Map.of("result", peRatio),
                "complete",
                durationMs));
        session.storeMetric(new AgentMetricResult(
                company,
                ticker,
                "P/E ratio",
                "latest using FY" + plan.endYear() + " EPS",
                "calculate-pe-ratio",
                peRatio,
                "x",
                inputs));
        return step.withStatus("complete");
    }

    private AgentPlanStep executeQuoteStep(
            AgentPlanStep step,
            AgentSession session,
            List<AgentToolCall> turnToolCalls,
            List<String> turnWarnings) {

        String ticker = tickerFromStep(step);
        long started = System.nanoTime();
        MarketQuote quote = marketDataTool.getMarketQuote(ticker);
        long durationMs = elapsedMs(started);
        session.storeQuote(quote);
        if (!"ok".equals(quote.status())) {
            turnWarnings.add("Market quote " + quote.status() + ": " + quote.message());
        }
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", quote.status());
        output.put("price", quote.price());
        output.put("currency", quote.currency());
        output.put("source", quote.source());
        output.put("asOf", quote.asOf());
        output.put("freshness", quote.freshness());
        turnToolCalls.add(new AgentToolCall(
                "get-market-quote",
                Map.of("symbol", ticker),
                output,
                "ok".equals(quote.status()) ? "complete" : "warning",
                durationMs));
        return step.withStatus("ok".equals(quote.status()) ? "complete" : "blocked");
    }

    private AgentPlanStep executeSymbolResolutionStep(
            AgentPlanStep step,
            List<AgentToolCall> turnToolCalls) {

        String ticker = tickerFromStep(step);
        long started = System.nanoTime();
        CompanySymbolMatch match = companySymbolTool.searchCompanySymbols(ticker);
        long durationMs = elapsedMs(started);
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("company", match.company());
        output.put("symbol", match.symbol());
        output.put("exchange", match.exchange());
        output.put("provider", match.provider());
        output.put("status", match.status());
        output.put("confidence", match.confidence());
        output.put("message", match.message());
        boolean resolved = match.resolved() && ticker.equalsIgnoreCase(match.symbol());
        turnToolCalls.add(new AgentToolCall(
                "search-company-symbols",
                Map.of("query", ticker),
                output,
                resolved ? "complete" : "warning",
                durationMs));
        return step.withStatus(resolved ? "complete" : "blocked");
    }

    private AgentPlanStep executeFinancialStatementRetrievalStep(
            AgentPlanStep step,
            AgentPlan plan,
            AgentSession session,
            List<AgentToolCall> turnToolCalls,
            List<String> turnWarnings,
            String ticker) {

        long started = System.nanoTime();
        FinancialStatementResult result = financialStatementTool.getFinancialStatements(
                ticker,
                plan.companyByTicker().get(ticker),
                plan.startYear(),
                plan.endYear(),
                "income_statement",
                "annual");
        long durationMs = elapsedMs(started);
        List<SyntheticFilingEvidence> evidence = financialStatementEvidenceAdapter.toEvidence(result);
        session.storeEvidence(evidence);
        if (!"ok".equals(result.status()) && !"partial".equals(result.status())) {
            turnWarnings.add(result.provider() + " " + result.status() + ": " + result.message());
        }
        turnToolCalls.add(new AgentToolCall(
                "get-financial-statements",
                Map.of(
                        "provider", result.provider(),
                        "symbol", ticker,
                        "startYear", plan.startYear(),
                        "endYear", plan.endYear(),
                        "statementType", "income_statement",
                        "period", "annual"),
                Map.of(
                        "status", result.status(),
                        "message", result.message(),
                        "rows", result.rows().size(),
                        "missingFields", result.missingFields()),
                ("ok".equals(result.status()) || "partial".equals(result.status())) ? "complete" : "warning",
                durationMs));
        return step.withStatus(evidence.isEmpty() ? "blocked" : "complete");
    }

    private List<SyntheticFilingEvidence> relevantEvidence(AgentPlan plan, AgentSession session) {
        return plan.tickers().stream()
                .flatMap(ticker -> session.evidenceFor(ticker, plan.startYear(), plan.endYear()).stream())
                .toList();
    }

    private List<ExtractedFinancialValue> relevantValues(AgentPlan plan, AgentSession session) {
        return plan.tickers().stream()
                .flatMap(ticker -> session.valuesFor(
                        ticker, plan.startYear(), plan.endYear(), plan.requiredFields()).stream())
                .toList();
    }

    private String tickerFromStep(AgentPlanStep step) {
        return step.id().substring(step.id().lastIndexOf('-') + 1);
    }

    private boolean isExternalFundamentals(AgentPlan plan) {
        return "external-fundamentals".equals(plan.dataSource());
    }

    private long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}

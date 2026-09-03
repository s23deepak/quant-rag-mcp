package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;
import com.example.finqa.external.MarketQuote;

public class AgentSession {

    private final String sessionId;
    private final List<String> messages = new ArrayList<>();
    private final Set<String> knownTickers = new LinkedHashSet<>();
    private final Set<String> latestTickers = new LinkedHashSet<>();
    private final Set<Integer> knownYears = new LinkedHashSet<>();
    private final Map<String, SyntheticFilingEvidence> evidenceByDocId = new LinkedHashMap<>();
    private final Map<String, ExtractedFinancialValue> valuesByKey = new LinkedHashMap<>();
    private final Map<String, AgentMetricResult> metricsByKey = new LinkedHashMap<>();
    private final Map<String, MarketQuote> quoteByTicker = new LinkedHashMap<>();
    private final List<AgentToolCall> toolCalls = new ArrayList<>();
    private final List<CalculationTrace> calculationTrace = new ArrayList<>();
    private String latestAnswer;

    public AgentSession(String sessionId) {
        this.sessionId = sessionId;
    }

    public String sessionId() {
        return sessionId;
    }

    public static AgentSession fromSnapshot(AgentSessionSnapshot snapshot) {
        AgentSession session = new AgentSession(snapshot.sessionId());
        if (snapshot.messages() != null) {
            session.messages.addAll(snapshot.messages());
        }
        if (snapshot.knownTickers() != null) {
            session.knownTickers.addAll(snapshot.knownTickers());
        }
        if (snapshot.latestTickers() != null) {
            session.latestTickers.addAll(snapshot.latestTickers());
        }
        if (snapshot.knownYears() != null) {
            session.knownYears.addAll(snapshot.knownYears());
        }
        if (snapshot.evidence() != null) {
            session.storeEvidence(snapshot.evidence());
        }
        if (snapshot.extractedValues() != null) {
            session.storeValues(snapshot.extractedValues());
        }
        if (snapshot.metrics() != null) {
            snapshot.metrics().forEach(session::storeMetric);
        }
        if (snapshot.toolCalls() != null) {
            session.toolCalls.addAll(snapshot.toolCalls());
        }
        if (snapshot.calculationTrace() != null) {
            session.calculationTrace.addAll(snapshot.calculationTrace());
        }
        session.latestAnswer = snapshot.latestAnswer();
        return session;
    }

    public AgentSessionSnapshot snapshot() {
        return new AgentSessionSnapshot(
                sessionId,
                List.copyOf(messages),
                knownTickers(),
                latestTickers(),
                knownYears(),
                List.copyOf(evidenceByDocId.values()),
                List.copyOf(valuesByKey.values()),
                List.copyOf(metricsByKey.values()),
                List.copyOf(toolCalls),
                List.copyOf(calculationTrace),
                latestAnswer);
    }

    public void addMessage(String role, String content) {
        messages.add(role + ": " + content);
    }

    public void rememberTickers(Collection<String> tickers) {
        for (String ticker : tickers) {
            if (ticker != null && !ticker.isBlank()) {
                knownTickers.add(ticker.toUpperCase());
            }
        }
    }

    public List<String> knownTickers() {
        return List.copyOf(knownTickers);
    }

    public void rememberLatestTickers(Collection<String> tickers) {
        latestTickers.clear();
        for (String ticker : tickers) {
            if (ticker != null && !ticker.isBlank()) {
                latestTickers.add(ticker.toUpperCase());
            }
        }
    }

    public List<String> latestTickers() {
        return List.copyOf(latestTickers);
    }

    public void rememberYears(Integer startYear, Integer endYear) {
        if (startYear == null || endYear == null) {
            return;
        }
        for (int year = startYear; year <= endYear; year++) {
            knownYears.add(year);
        }
    }

    public List<Integer> knownYears() {
        return knownYears.stream().sorted().toList();
    }

    public void storeEvidence(List<SyntheticFilingEvidence> evidence) {
        for (SyntheticFilingEvidence item : evidence) {
            if (item.docId() != null && !item.docId().isBlank()) {
                evidenceByDocId.put(item.docId(), item);
            }
            if (item.ticker() != null && !item.ticker().isBlank()) {
                knownTickers.add(item.ticker());
            }
            if (item.fiscalYear() != null) {
                knownYears.add(item.fiscalYear());
            }
        }
    }

    public List<SyntheticFilingEvidence> evidenceFor(String ticker, Integer startYear, Integer endYear) {
        return evidenceByDocId.values().stream()
                .filter(item -> item.ticker().equalsIgnoreCase(ticker))
                .filter(item -> startYear == null || item.fiscalYear() >= startYear)
                .filter(item -> endYear == null || item.fiscalYear() <= endYear)
                .sorted(Comparator.comparing(SyntheticFilingEvidence::fiscalYear))
                .toList();
    }

    public boolean hasEvidenceFor(String ticker, Integer startYear, Integer endYear) {
        if (startYear == null || endYear == null) {
            return false;
        }
        return evidenceFor(ticker, startYear, endYear).size() == (endYear - startYear + 1);
    }

    public void storeValues(List<ExtractedFinancialValue> values) {
        for (ExtractedFinancialValue value : values) {
            valuesByKey.put(valueKey(value.ticker(), value.fiscalYear(), value.field()), value);
        }
    }

    public List<ExtractedFinancialValue> valuesFor(
            String ticker,
            Integer startYear,
            Integer endYear,
            List<String> fields) {

        return valuesByKey.values().stream()
                .filter(value -> value.ticker().equalsIgnoreCase(ticker))
                .filter(value -> startYear == null || value.fiscalYear() >= startYear)
                .filter(value -> endYear == null || value.fiscalYear() <= endYear)
                .filter(value -> fields == null || fields.isEmpty() || fields.contains(value.field()))
                .sorted(Comparator
                        .comparing(ExtractedFinancialValue::fiscalYear)
                        .thenComparing(ExtractedFinancialValue::field))
                .toList();
    }

    public boolean hasValuesFor(String ticker, Integer startYear, Integer endYear, List<String> fields) {
        if (startYear == null || endYear == null) {
            return false;
        }
        for (int year = startYear; year <= endYear; year++) {
            for (String field : fields) {
                Optional<ExtractedFinancialValue> value = findValue(ticker, year, field);
                if (value.isEmpty() || !"present".equals(value.get().status())) {
                    return false;
                }
            }
        }
        return true;
    }

    public Optional<ExtractedFinancialValue> findValue(String ticker, Integer fiscalYear, String field) {
        return Optional.ofNullable(valuesByKey.get(valueKey(ticker, fiscalYear, field)));
    }

    public void storeMetric(AgentMetricResult metric) {
        metricsByKey.put(metricKey(metric.ticker(), metric.metric(), metric.period()), metric);
    }

    public List<AgentMetricResult> metricsFor(List<String> tickers, Integer startYear, Integer endYear) {
        return metricsByKey.values().stream()
                .filter(metric -> tickers.stream().anyMatch(ticker -> ticker.equalsIgnoreCase(metric.ticker())))
                .filter(metric -> isInPeriod(metric.period(), startYear, endYear))
                .sorted(Comparator
                        .comparing(AgentMetricResult::ticker)
                        .thenComparing(AgentMetricResult::period)
                        .thenComparing(AgentMetricResult::metric))
                .toList();
    }

    public boolean hasOperatingMarginsFor(String ticker, Integer startYear, Integer endYear) {
        if (startYear == null || endYear == null) {
            return false;
        }
        for (int year = startYear; year <= endYear; year++) {
            if (!metricsByKey.containsKey(metricKey(ticker, "Operating margin", String.valueOf(year)))) {
                return false;
            }
        }
        return metricsByKey.containsKey(metricKey(ticker, "Percentage change in operating margin",
                startYear + " to " + endYear));
    }

    public void addToolCalls(List<AgentToolCall> calls) {
        toolCalls.addAll(calls);
    }

    public void addCalculationTrace(CalculationTrace trace) {
        calculationTrace.add(trace);
    }

    public void storeQuote(MarketQuote quote) {
        if (quote != null && quote.symbol() != null && !quote.symbol().isBlank()) {
            quoteByTicker.put(quote.symbol().toUpperCase(), quote);
        }
    }

    public Optional<MarketQuote> quoteFor(String ticker) {
        return Optional.ofNullable(quoteByTicker.get(ticker.toUpperCase()));
    }

    public List<CalculationTrace> calculationTrace() {
        return List.copyOf(calculationTrace);
    }

    public void latestAnswer(String latestAnswer) {
        this.latestAnswer = latestAnswer;
    }

    public String latestAnswer() {
        return latestAnswer;
    }

    private static String valueKey(String ticker, Integer fiscalYear, String field) {
        return ticker.toUpperCase() + "|" + fiscalYear + "|" + field;
    }

    private static String metricKey(String ticker, String metric, String period) {
        return ticker.toUpperCase() + "|" + metric + "|" + period;
    }

    private static boolean isInPeriod(String period, Integer startYear, Integer endYear) {
        if (startYear == null || endYear == null) {
            return true;
        }
        if (period.matches("\\d{4}")) {
            int year = Integer.parseInt(period);
            return year >= startYear && year <= endYear;
        }
        return period.contains(String.valueOf(startYear)) || period.contains(String.valueOf(endYear));
    }
}

package com.example.finqa.external;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class CompanySymbolResolver {

    private static final Pattern EXPLICIT_TICKER = Pattern.compile("^[A-Z]{1,5}(?:[.-][A-Z]{1,3})?$");
    private static final Map<String, String> DEFAULT_ALIASES = Map.of(
            "apple", "AAPL",
            "apple inc", "AAPL",
            "microsoft", "MSFT",
            "microsoft corporation", "MSFT",
            "google", "GOOG",
            "alphabet", "GOOG",
            "alphabet inc", "GOOG",
            "samsung", "005930.KS",
            "samsung electronics", "005930.KS");
    private static final Map<String, String> UNSUPPORTED_PRIVATE_COMPANIES = Map.of(
            "openai", "OpenAI is not publicly traded, so no supported public fundamentals symbol is available.",
            "openai inc", "OpenAI is not publicly traded, so no supported public fundamentals symbol is available.",
            "openai incorporated", "OpenAI is not publicly traded, so no supported public fundamentals symbol is available.",
            "open ai", "OpenAI is not publicly traded, so no supported public fundamentals symbol is available.");

    private final Map<String, String> aliases;
    private final FinancialStatementProvider provider;

    @Autowired
    public CompanySymbolResolver(Environment environment, FinancialStatementProvider provider) {
        this.aliases = configuredAliases(environment);
        this.provider = provider;
    }

    public CompanySymbolResolver(Map<String, String> aliases, FinancialStatementProvider provider) {
        this.aliases = normalizedAliases(aliases);
        this.provider = provider;
    }

    public CompanySymbolMatch resolve(String companyOrSymbol) {
        String candidate = companyOrSymbol == null ? "" : companyOrSymbol.trim();
        if (candidate.isBlank()) {
            return unresolved("", "Company or ticker is required.");
        }
        if (EXPLICIT_TICKER.matcher(candidate).matches()) {
            return new CompanySymbolMatch(candidate, candidate, null, "manual", "resolved",
                    1.0, "Explicit ticker supplied.");
        }

        String alias = aliases.get(normalize(candidate));
        if (alias != null) {
            return new CompanySymbolMatch(candidate, alias, null, "manual", "resolved",
                    0.99, "Resolved from configured fundamentals alias.");
        }

        String unsupportedReason = UNSUPPORTED_PRIVATE_COMPANIES.get(normalize(candidate));
        if (unsupportedReason != null) {
            return unresolved(candidate, unsupportedReason);
        }

        List<CompanySymbolMatch> providerMatches = provider.searchSymbols(candidate).stream()
                .filter(CompanySymbolMatch::resolved)
                .toList();
        if (providerMatches.size() == 1) {
            return providerMatches.get(0);
        }
        if (providerMatches.size() > 1) {
            CompanySymbolMatch top = providerMatches.get(0);
            CompanySymbolMatch second = providerMatches.get(1);
            if (top.confidence() >= 0.85 && top.confidence() - second.confidence() >= 0.10) {
                return top;
            }
            return new CompanySymbolMatch(candidate, null, null, provider.name(), "ambiguous",
                    0.0, "Multiple symbol candidates were found; ask for a ticker. Candidates: "
                            + summarizeCandidates(providerMatches));
        }
        return unresolved(candidate, candidate
                + " requires official-publication data or a configured fundamentals symbol; no supported source is currently configured.");
    }

    private CompanySymbolMatch unresolved(String candidate, String message) {
        return new CompanySymbolMatch(candidate, null, null, provider.name(), "missing_symbol", 0.0, message);
    }

    private static Map<String, String> configuredAliases(Environment environment) {
        Map<String, String> merged = new LinkedHashMap<>(DEFAULT_ALIASES);
        for (String key : List.of("apple", "google", "microsoft", "samsung")) {
            String configured = environment.getProperty("fundamentals.aliases." + key);
            if (configured != null && !configured.isBlank()) {
                merged.put(key, configured.trim().toUpperCase(Locale.ROOT));
            }
        }
        return normalizedAliases(merged);
    }

    private static Map<String, String> normalizedAliases(Map<String, String> source) {
        Map<String, String> normalized = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && value != null && !value.isBlank()) {
                normalized.put(normalize(key), value.trim().toUpperCase(Locale.ROOT));
            }
        });
        return Map.copyOf(normalized);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replace(".", "").trim();
    }

    private static String summarizeCandidates(List<CompanySymbolMatch> matches) {
        return matches.stream()
                .limit(5)
                .map(match -> match.symbol()
                        + " ("
                        + match.company()
                        + (match.exchange() == null || match.exchange().isBlank() ? "" : ", " + match.exchange())
                        + ")")
                .toList()
                .toString();
    }
}

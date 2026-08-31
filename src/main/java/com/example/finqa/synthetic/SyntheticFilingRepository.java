package com.example.finqa.synthetic;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

@Repository
public class SyntheticFilingRepository {

    private static final Path DEFAULT_PATH = Path.of("data", "synthetic-filings", "filings.json");

    private final List<SyntheticFiling> filings;

    @Autowired
    public SyntheticFilingRepository(ObjectMapper objectMapper) {
        this(loadDefault(objectMapper));
    }

    public SyntheticFilingRepository(List<SyntheticFiling> filings) {
        this.filings = List.copyOf(filings);
    }

    public List<SyntheticFiling> findAll() {
        return filings;
    }

    public List<SyntheticFilingEvidence> search(
            String query,
            String ticker,
            String company,
            Integer startYear,
            Integer endYear,
            String documentType) {

        String normalizedQuery = normalize(query);
        String normalizedTicker = normalize(ticker);
        String normalizedCompany = normalize(company);
        String normalizedDocumentType = normalize(documentType);
        Set<String> inferredTickers = inferTickers(normalizedQuery);

        return filings.stream()
                .filter(filing -> normalizedTicker.isBlank()
                        || normalize(filing.ticker()).equals(normalizedTicker))
                .filter(filing -> normalizedCompany.isBlank()
                        || normalize(filing.company()).contains(normalizedCompany))
                .filter(filing -> inferredTickers.isEmpty()
                        || inferredTickers.contains(normalize(filing.ticker())))
                .filter(filing -> startYear == null || filing.fiscalYear() >= startYear)
                .filter(filing -> endYear == null || filing.fiscalYear() <= endYear)
                .filter(filing -> normalizedDocumentType.isBlank()
                        || normalize(filing.documentType()).equals(normalizedDocumentType))
                .sorted(Comparator
                        .comparing(SyntheticFiling::ticker)
                        .thenComparing(SyntheticFiling::fiscalYear))
                .map(this::toEvidence)
                .toList();
    }

    public String companyForTicker(String ticker) {
        String normalizedTicker = normalize(ticker);
        return filings.stream()
                .filter(filing -> normalize(filing.ticker()).equals(normalizedTicker))
                .map(SyntheticFiling::company)
                .findFirst()
                .orElse(ticker);
    }

    public Set<String> inferTickers(String query) {
        String normalizedQuery = normalize(query);
        Set<String> tickers = new HashSet<>();
        for (SyntheticFiling filing : filings) {
            String normalizedTicker = normalize(filing.ticker());
            String normalizedCompany = normalize(filing.company());
            if (normalizedQuery.contains(normalizedTicker) || normalizedQuery.contains(normalizedCompany)) {
                tickers.add(normalizedTicker);
            }
        }
        if (normalizedQuery.contains("acme")) {
            tickers.add("acme");
        }
        if (normalizedQuery.contains("betaretail") || normalizedQuery.contains("beta retail")) {
            tickers.add("beta");
        }
        if (normalizedQuery.contains("northwind")) {
            tickers.add("nwin");
        }
        if (normalizedQuery.contains("google") || normalizedQuery.contains("alphabet")) {
            tickers.add("goog");
        }
        return tickers;
    }

    public boolean mentionsKnownCompany(String query) {
        return !inferTickers(query).isEmpty();
    }

    private SyntheticFilingEvidence toEvidence(SyntheticFiling filing) {
        return new SyntheticFilingEvidence(
                filing.docId(),
                filing.company(),
                filing.ticker(),
                filing.fiscalYear(),
                filing.documentType(),
                filing.text(),
                filing.facts());
    }

    private static List<SyntheticFiling> loadDefault(ObjectMapper objectMapper) {
        if (!Files.exists(DEFAULT_PATH)) {
            return List.of();
        }
        try (InputStream in = Files.newInputStream(DEFAULT_PATH)) {
            List<SyntheticFiling> loaded = objectMapper.readValue(in, new TypeReference<>() {});
            return new ArrayList<>(loaded);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load synthetic filings from " + DEFAULT_PATH, ex);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }
}

package com.example.finqa.synthetic;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.ai.document.Document;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter.Expression;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class SyntheticFilingRetrievalTool {

    private final SyntheticFilingRepository repository;
    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final MeterRegistry meterRegistry;

    @Autowired
    public SyntheticFilingRetrievalTool(
            SyntheticFilingRepository repository,
            MeterRegistry meterRegistry,
            ObjectProvider<VectorStore> vectorStoreProvider) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
        this.vectorStoreProvider = vectorStoreProvider;
    }

    public SyntheticFilingRetrievalTool(SyntheticFilingRepository repository, MeterRegistry meterRegistry) {
        this(repository, meterRegistry, fixedVectorStoreProvider(null));
    }

    SyntheticFilingRetrievalTool(
            SyntheticFilingRepository repository,
            MeterRegistry meterRegistry,
            VectorStore vectorStore) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
        this.vectorStoreProvider = fixedVectorStoreProvider(vectorStore);
    }

    private static ObjectProvider<VectorStore> fixedVectorStoreProvider(VectorStore vectorStore) {
        return new ObjectProvider<>() {
            @Override
            public VectorStore getObject(Object... args) {
                return vectorStore;
            }

            @Override
            public VectorStore getIfAvailable() {
                return vectorStore;
            }

            @Override
            public VectorStore getIfUnique() {
                return vectorStore;
            }

            @Override
            public VectorStore getObject() {
                return vectorStore;
            }
        };
    }

    @McpTool(
        name = "retrieve-synthetic-filing-context",
        description = "Retrieves synthetic financial filing snippets by company, ticker, year range, and query."
    )
    public List<SyntheticFilingEvidence> retrieveSyntheticFilingContext(
            @McpToolParam(description = "Natural-language retrieval query", required = true) String query,
            @McpToolParam(description = "Optional ticker, such as ACME", required = false) String ticker,
            @McpToolParam(description = "Optional company name", required = false) String company,
            @McpToolParam(description = "Optional first fiscal year", required = false) Integer startYear,
            @McpToolParam(description = "Optional last fiscal year", required = false) Integer endYear,
            @McpToolParam(description = "Optional document type", required = false) String documentType) {

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            List<SyntheticFilingEvidence> repositoryMatches = repository.search(
                    query, ticker, company, startYear, endYear, documentType);
            List<SyntheticFilingEvidence> result = retrieveFromVectorStore(query, repositoryMatches);
            meterRegistry.counter("mcp.tool.calls", "tool", "retrieve-synthetic-filing-context").increment();
            return result;
        } finally {
            sample.stop(meterRegistry.timer("mcp.tool.duration", "tool", "retrieve-synthetic-filing-context"));
        }
    }

    private List<SyntheticFilingEvidence> retrieveFromVectorStore(
            String query,
            List<SyntheticFilingEvidence> repositoryMatches) {

        if (repositoryMatches.isEmpty()) {
            return repositoryMatches;
        }

        VectorStore vectorStore;
        try {
            vectorStore = vectorStoreProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            return repositoryMatches;
        }
        if (vectorStore == null) {
            return repositoryMatches;
        }

        List<Object> docIds = repositoryMatches.stream()
                .map(SyntheticFilingEvidence::docId)
                .map(Object.class::cast)
                .toList();

        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(repositoryMatches.size())
                .filterExpression(syntheticFilingFilter(docIds))
                .build();

        List<SyntheticFilingEvidence> vectorMatches = vectorStore.similaritySearch(request)
                .stream()
                .map(SyntheticFilingRetrievalTool::toEvidence)
                .sorted(SyntheticFilingRetrievalTool::compareEvidence)
                .toList();

        return vectorMatches.isEmpty() ? repositoryMatches : vectorMatches;
    }

    private static Expression syntheticFilingFilter(List<Object> docIds) {
        FilterExpressionBuilder builder = new FilterExpressionBuilder();
        var sourceFilter = builder.eq("source", "synthetic-filings");
        var docFilter = docIds.size() == 1
                ? builder.eq("docId", docIds.get(0))
                : builder.in("docId", docIds);
        return builder.and(sourceFilter, docFilter).build();
    }

    private static SyntheticFilingEvidence toEvidence(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        return new SyntheticFilingEvidence(
                stringMetadata(metadata, "docId", document.getId()),
                stringMetadata(metadata, "company", ""),
                stringMetadata(metadata, "ticker", ""),
                integerMetadata(metadata, "fiscalYear"),
                stringMetadata(metadata, "documentType", ""),
                document.getText(),
                factMetadata(metadata));
    }

    private static Map<String, Double> factMetadata(Map<String, Object> metadata) {
        Map<String, Double> facts = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            if (key.startsWith("fact_") && value instanceof Number number) {
                facts.put(key.substring("fact_".length()), number.doubleValue());
            }
        });
        return facts;
    }

    private static int compareEvidence(SyntheticFilingEvidence left, SyntheticFilingEvidence right) {
        int ticker = left.ticker().compareTo(right.ticker());
        if (ticker != 0) {
            return ticker;
        }
        return left.fiscalYear().compareTo(right.fiscalYear());
    }

    private static String stringMetadata(Map<String, Object> metadata, String key, String defaultValue) {
        Object value = metadata.get(key);
        return value == null ? defaultValue : value.toString();
    }

    private static Integer integerMetadata(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Integer.parseInt(text);
        }
        return null;
    }
}

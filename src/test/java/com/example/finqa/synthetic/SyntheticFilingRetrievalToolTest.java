package com.example.finqa.synthetic;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter.Expression;

import static org.assertj.core.api.Assertions.assertThat;

class SyntheticFilingRetrievalToolTest {

    private final SyntheticFilingRepository repository = new SyntheticFilingRepository(new ObjectMapper());

    @Test
    void retrieveSyntheticFilingContext_usesVectorStoreWhenAvailable() {
        CapturingVectorStore vectorStore = new CapturingVectorStore();
        vectorStore.results.add(new Document("ACME-2021-ANNUAL",
                "Acme Cloud Systems reported net sales of 1000.0 million in fiscal 2021.",
                Map.of(
                        "docId", "ACME-2021-ANNUAL",
                        "company", "Acme Cloud Systems",
                        "ticker", "ACME",
                        "fiscalYear", 2021,
                        "documentType", "annual_report",
                        "source", "synthetic-filings",
                        "fact_netSales", 1000.0,
                        "fact_operatingIncome", 100.0)));
        SyntheticFilingRetrievalTool tool = new SyntheticFilingRetrievalTool(
                repository, new SimpleMeterRegistry(), vectorStore);

        List<SyntheticFilingEvidence> evidence = tool.retrieveSyntheticFilingContext(
                "Acme operating income", "ACME", null, 2021, 2021, "annual_report");

        assertThat(vectorStore.request).isNotNull();
        assertThat(vectorStore.request.getQuery()).isEqualTo("Acme operating income");
        assertThat(vectorStore.request.getTopK()).isEqualTo(1);
        assertThat(vectorStore.request.getFilterExpression()).isNotNull();
        assertThat(evidence).hasSize(1);
        assertThat(evidence.get(0).docId()).isEqualTo("ACME-2021-ANNUAL");
        assertThat(evidence.get(0).facts())
                .containsEntry("netSales", 1000.0)
                .containsEntry("operatingIncome", 100.0);
    }

    @Test
    void retrieveSyntheticFilingContext_fallsBackToRepositoryWhenVectorStoreIsEmpty() {
        SyntheticFilingRetrievalTool tool = new SyntheticFilingRetrievalTool(
                repository, new SimpleMeterRegistry(), new CapturingVectorStore());

        List<SyntheticFilingEvidence> evidence = tool.retrieveSyntheticFilingContext(
                "Google operating margin", null, null, 2021, 2023, "annual_report");

        assertThat(evidence)
                .hasSize(3)
                .extracting(SyntheticFilingEvidence::docId)
                .containsExactly("GOOG-2021-ANNUAL", "GOOG-2022-ANNUAL", "GOOG-2023-ANNUAL");
    }

    @Test
    void retrieveSyntheticFilingContext_usesRepositoryWhenVectorStoreIsUnavailable() {
        SyntheticFilingRetrievalTool tool = new SyntheticFilingRetrievalTool(
                repository, new SimpleMeterRegistry());

        List<SyntheticFilingEvidence> evidence = tool.retrieveSyntheticFilingContext(
                "Northwind operating margin", "NWIN", null, 2022, 2023, "annual_report");

        assertThat(evidence)
                .hasSize(2)
                .extracting(SyntheticFilingEvidence::docId)
                .containsExactly("NWIN-2022-ANNUAL", "NWIN-2023-ANNUAL");
    }

    private static class CapturingVectorStore implements VectorStore {

        private final List<Document> results = new ArrayList<>();
        private SearchRequest request;

        @Override
        public void add(List<Document> documents) {
        }

        @Override
        public void delete(List<String> idList) {
        }

        @Override
        public void delete(Expression filterExpression) {
        }

        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            this.request = request;
            return results;
        }
    }
}

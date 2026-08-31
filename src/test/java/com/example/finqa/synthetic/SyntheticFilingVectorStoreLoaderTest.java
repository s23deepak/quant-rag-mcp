package com.example.finqa.synthetic;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter.Expression;
import org.springframework.boot.ApplicationRunner;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class SyntheticFilingVectorStoreLoaderTest {

    private final SyntheticFilingRepository repository = new SyntheticFilingRepository(new ObjectMapper());

    @Test
    void toDocuments_preservesFilingTextAndCitationMetadata() {
        List<Document> documents = SyntheticFilingVectorStoreLoader.toDocuments(repository.findAll());

        assertThat(documents).hasSize(12);
        Document goog2023 = documents.stream()
                .filter(document -> document.getId().equals("GOOG-2023-ANNUAL"))
                .findFirst()
                .orElseThrow();

        assertThat(goog2023.getText()).contains("Alphabet Inc. reported net sales");
        assertThat(goog2023.getMetadata())
                .containsEntry("id", "GOOG-2023-ANNUAL")
                .containsEntry("docId", "GOOG-2023-ANNUAL")
                .containsEntry("source", "synthetic-filings")
                .containsEntry("company", "Alphabet Inc.")
                .containsEntry("ticker", "GOOG")
                .containsEntry("fiscalYear", 2023)
                .containsEntry("documentType", "annual_report")
                .containsEntry("fact_netSales", 307400.0)
                .containsEntry("fact_operatingIncome", 84290.0);
    }

    @Test
    void syntheticFilingIngestor_indexesAllAnnualReports() throws Exception {
        CapturingVectorStore vectorStore = new CapturingVectorStore();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MockEnvironment env = new MockEnvironment()
                .withProperty("synthetic-filings.ingest.enabled", "true")
                .withProperty("synthetic-filings.ingest.batch-size", "5");
        SyntheticFilingVectorStoreLoader loader = new SyntheticFilingVectorStoreLoader();

        ApplicationRunner runner = loader.syntheticFilingIngestor(vectorStore, repository, env, meterRegistry);
        runner.run(null);

        assertThat(vectorStore.addedDocuments).hasSize(12);
        assertThat(vectorStore.batchSizes).containsExactly(5, 5, 2);
        assertThat(vectorStore.addedDocuments)
                .extracting(Document::getId)
                .contains("ACME-2021-ANNUAL", "BETA-2022-ANNUAL", "NWIN-2023-ANNUAL", "GOOG-2023-ANNUAL");
        assertThat(meterRegistry.counter("synthetic.filings.ingested.documents").count()).isEqualTo(12.0);
    }

    @Test
    void syntheticFilingIngestor_canBeDisabled() throws Exception {
        CapturingVectorStore vectorStore = new CapturingVectorStore();
        MockEnvironment env = new MockEnvironment()
                .withProperty("synthetic-filings.ingest.enabled", "false");
        SyntheticFilingVectorStoreLoader loader = new SyntheticFilingVectorStoreLoader();

        ApplicationRunner runner = loader.syntheticFilingIngestor(
                vectorStore, repository, env, new SimpleMeterRegistry());
        runner.run(null);

        assertThat(vectorStore.addedDocuments).isEmpty();
    }

    private static class CapturingVectorStore implements VectorStore {

        private final List<Document> addedDocuments = new ArrayList<>();
        private final List<Integer> batchSizes = new ArrayList<>();

        @Override
        public void add(List<Document> documents) {
            batchSizes.add(documents.size());
            addedDocuments.addAll(documents);
        }

        @Override
        public void delete(List<String> idList) {
        }

        @Override
        public void delete(Expression filterExpression) {
        }

        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            return List.of();
        }
    }
}

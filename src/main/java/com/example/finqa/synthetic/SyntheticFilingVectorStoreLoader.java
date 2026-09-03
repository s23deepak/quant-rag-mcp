package com.example.finqa.synthetic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Loads checked-in synthetic filing records into the configured vector store.
 *
 * <p>The deterministic agent workflow still reads structured values from
 * {@link SyntheticFilingRepository}. This loader indexes the same filing text as
 * Spring AI documents so retrieval can exercise the Chroma path with stable
 * metadata for citations and filtering.
 */
@Configuration
public class SyntheticFilingVectorStoreLoader {

    private static final Logger log = LoggerFactory.getLogger(SyntheticFilingVectorStoreLoader.class);

    @Bean
    ApplicationRunner syntheticFilingIngestor(
            ObjectProvider<VectorStore> vectorStoreProvider,
            SyntheticFilingRepository repository,
            Environment env,
            MeterRegistry meterRegistry) {

        return args -> {
            boolean enabled = env.getProperty("synthetic-filings.ingest.enabled", Boolean.class, true);
            if (!enabled) {
                log.info("Synthetic filing ingestion disabled (synthetic-filings.ingest.enabled=false) - skipping.");
                return;
            }

            VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
            if (vectorStore == null) {
                log.info("Synthetic filing ingestion skipped because no VectorStore is configured.");
                return;
            }

            List<SyntheticFiling> filings = repository.findAll();
            if (filings.isEmpty()) {
                log.warn("No synthetic filings found - skipping vector store ingestion.");
                return;
            }

            int batchSize = env.getProperty("synthetic-filings.ingest.batch-size", Integer.class, 100);
            List<List<Document>> batches = batchDocuments(toDocuments(filings), batchSize);
            for (int i = 0; i < batches.size(); i++) {
                List<Document> batch = batches.get(i);
                log.info("Ingesting synthetic filing batch {}/{} ({} documents)",
                        i + 1, batches.size(), batch.size());
                vectorStore.add(batch);
            }

            int documentCount = batches.stream().mapToInt(List::size).sum();
            log.info("Synthetic filing ingestion complete. {} documents added to vector store.", documentCount);
            meterRegistry.counter("synthetic.filings.ingested.documents").increment(documentCount);
        };
    }

    ApplicationRunner syntheticFilingIngestor(
            VectorStore vectorStore,
            SyntheticFilingRepository repository,
            Environment env,
            MeterRegistry meterRegistry) {
        return syntheticFilingIngestor(fixedVectorStoreProvider(vectorStore), repository, env, meterRegistry);
    }

    static List<Document> toDocuments(List<SyntheticFiling> filings) {
        List<Document> documents = new ArrayList<>(filings.size());
        for (SyntheticFiling filing : filings) {
            documents.add(new Document(filing.docId(), filing.text(), metadataFor(filing)));
        }
        return documents;
    }

    private static Map<String, Object> metadataFor(SyntheticFiling filing) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("id", filing.docId());
        metadata.put("docId", filing.docId());
        metadata.put("source", "synthetic-filings");
        metadata.put("company", filing.company());
        metadata.put("ticker", filing.ticker());
        metadata.put("fiscalYear", filing.fiscalYear());
        metadata.put("documentType", filing.documentType());
        filing.facts().forEach((field, value) -> metadata.put("fact_" + field, value));
        return metadata;
    }

    private static List<List<Document>> batchDocuments(List<Document> documents, int batchSize) {
        int safeBatchSize = Math.max(1, batchSize);
        List<List<Document>> batches = new ArrayList<>();
        for (int i = 0; i < documents.size(); i += safeBatchSize) {
            batches.add(documents.subList(i, Math.min(i + safeBatchSize, documents.size())));
        }
        return batches;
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
}

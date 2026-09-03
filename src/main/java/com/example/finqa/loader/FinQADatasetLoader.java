package com.example.finqa.loader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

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
import org.springframework.core.io.FileSystemResource;

/**
 * Loads the FinQA dataset into the Chroma vector store on startup.
 *
 * <p>The dataset path is configurable via {@code finqa.dataset.path} (see application.yml).
 * If {@code finqa.ingest.enabled=false} or the file is missing, ingestion is skipped
 * so the application can still start (useful in CI / when running with a pre-populated store).
 *
 * <p>Each FinQA record becomes one {@link Document} whose content is the concatenation
 * of {@code pre_text}, a markdown-rendered table, and {@code post_text}. Metadata
 * captures the {@code id}, the natural-language {@code question}, the DSL {@code program},
 * and the {@code gold} answer so downstream tools can verify computations.
 */
@Configuration
public class FinQADatasetLoader {

    private static final Logger log = LoggerFactory.getLogger(FinQADatasetLoader.class);

    @Bean
    ApplicationRunner finqaIngestor(ObjectProvider<VectorStore> vectorStoreProvider, ObjectMapper objectMapper,
                                     Environment env, MeterRegistry meterRegistry) {
        return args -> {
            boolean enabled = env.getProperty("finqa.ingest.enabled", Boolean.class, true);
            if (!enabled) {
                log.info("FinQA ingestion disabled (finqa.ingest.enabled=false) — skipping.");
                return;
            }

            VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
            if (vectorStore == null) {
                log.info("FinQA ingestion skipped because no VectorStore is configured.");
                return;
            }

            String rawPath = env.getProperty("finqa.dataset.path");
            int batchSize = env.getProperty("finqa.ingest.batch-size", Integer.class, 200);
            int maxRecords = env.getProperty("finqa.ingest.max-records", Integer.class, -1);

            if (rawPath == null || rawPath.isBlank()) {
                log.warn("No finqa.dataset.path set — skipping ingestion.");
                return;
            }
            Path datasetPath = Path.of(rawPath);
            if (!Files.exists(datasetPath)) {
                log.warn("FinQA dataset not found at {} — skipping ingestion. " +
                         "Place train.json there to enable RAG retrieval.", datasetPath);
                return;
            }

            log.info("Loading FinQA dataset from {} ...", datasetPath);
            List<FinQAEntry> entries = loadEntries(objectMapper, datasetPath);
            log.info("Parsed {} FinQA entries.", entries.size());

            if (maxRecords > 0 && entries.size() > maxRecords) {
                entries = entries.subList(0, maxRecords);
                log.info("Truncated to {} entries (finqa.ingest.max-records).", maxRecords);
            }

            List<List<Document>> batches = batchDocuments(toDocuments(entries), batchSize);
            for (int i = 0; i < batches.size(); i++) {
                List<Document> batch = batches.get(i);
                log.info("Ingesting batch {}/{} ({} documents)", i + 1, batches.size(), batch.size());
                vectorStore.add(batch);
            }
            log.info("FinQA ingestion complete. {} documents added to vector store.",
                    batches.stream().mapToInt(List::size).sum());
            meterRegistry.counter("finqa.ingested.documents").increment(
                    batches.stream().mapToInt(List::size).sum());
        };
    }

    private List<FinQAEntry> loadEntries(ObjectMapper objectMapper, Path datasetPath) throws IOException {
        try (InputStream in = new FileSystemResource(datasetPath).getInputStream()) {
            return objectMapper.readValue(in, new TypeReference<List<FinQAEntry>>() {});
        }
    }

    private List<Document> toDocuments(List<FinQAEntry> entries) {
        List<Document> docs = new ArrayList<>(entries.size());
        for (FinQAEntry e : entries) {
            String table = renderTableAsMarkdown(e.getTable());
            StringBuilder content = new StringBuilder();
            e.getPreText().forEach(line -> content.append(line).append('\n'));
            if (!table.isBlank()) {
                content.append("\nTABLE:\n").append(table).append('\n');
            }
            e.getPostText().forEach(line -> content.append(line).append('\n'));
            if (e.getQa() != null && e.getQa().getQuestion() != null) {
                content.append("\nQuestion: ").append(e.getQa().getQuestion()).append('\n');
            }

            Map<String, Object> metadata = new HashMap<>();
            metadata.put("id", Objects.requireNonNullElse(e.getId(), "unknown"));
            metadata.put("source", "finqa");
            if (e.getQa() != null) {
                metadata.put("question", Objects.requireNonNullElse(e.getQa().getQuestion(), ""));
                metadata.put("program", Objects.requireNonNullElse(e.getQa().getProgram(), ""));
                metadata.put("gold", e.getQa().getGold() == null ? "" : e.getQa().getGold().toString());
            }
            docs.add(new Document(content.toString(), metadata));
        }
        return docs;
    }

    static String renderTableAsMarkdown(List<List<String>> table) {
        if (table == null || table.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < table.size(); r++) {
            List<String> row = table.get(r);
            sb.append("| ");
            sb.append(String.join(" | ", row));
            sb.append(" |\n");
            if (r == 0) {
                sb.append("|").append(" --- |".repeat(Math.max(1, row.size()))).append('\n');
            }
        }
        return sb.toString();
    }

    private List<List<Document>> batchDocuments(List<Document> docs, int batchSize) {
        List<List<Document>> batches = new ArrayList<>();
        for (int i = 0; i < docs.size(); i += batchSize) {
            batches.add(docs.subList(i, Math.min(i + batchSize, docs.size())));
        }
        return batches;
    }
}

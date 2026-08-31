package com.example.finqa.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter.Expression;

import static org.assertj.core.api.Assertions.assertThat;

class FinQARagToolTest {

    @Test
    void retrieveFinQAContext_filtersToFinqaSource() {
        CapturingVectorStore vectorStore = new CapturingVectorStore();
        vectorStore.results.add(new Document("finqa-1", "Revenue increased.", Map.of(
                "id", "finqa-1",
                "source", "finqa",
                "question", "What changed?")));
        FinQARagTool tool = new FinQARagTool(vectorStore, new SimpleMeterRegistry());

        String result = tool.retrieveFinQAContext("revenue");

        assertThat(result).contains("FinQA Document id=finqa-1");
        assertThat(vectorStore.request.getQuery()).isEqualTo("revenue");
        assertThat(vectorStore.request.getTopK()).isEqualTo(3);
        assertThat(vectorStore.request.getFilterExpression()).isNotNull();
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

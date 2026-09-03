package com.example.finqa.tools;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.stream.Collectors;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * MCP-exposed RAG tool that retrieves raw FinQA filing/context text from the
 * Chroma vector store.
 *
 * <p>The LLM calls this tool with a natural-language metric description; it
 * gets back the matching pre-text / table / post-text chunk. The LLM is then
 * expected to extract the numbers and hand them to {@code FinancialMathTools}
 * for deterministic calculation. This separation enforces the
 * Program-of-Thought pattern: <em>retrieve → extract → compute</em>.
 */
@Component
public class FinQARagTool {

    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final MeterRegistry meterRegistry;

    @Autowired
    public FinQARagTool(ObjectProvider<VectorStore> vectorStoreProvider, MeterRegistry meterRegistry) {
        this.vectorStoreProvider = vectorStoreProvider;
        this.meterRegistry = meterRegistry;
    }

    FinQARagTool(VectorStore vectorStore, MeterRegistry meterRegistry) {
        this(fixedVectorStoreProvider(vectorStore), meterRegistry);
    }

    @McpTool(
        name = "retrieve-finqa-context",
        description = "Retrieves raw financial text (pre-text, table, post-text) from the FinQA vector store " +
                      "for a given financial metric or natural-language query. Use this first, then extract " +
                      "numbers from the returned text and pass them to the math tools."
    )
    public String retrieveFinQAContext(
            @McpToolParam(description = "Natural-language query describing the metric to look up " +
                                         "(e.g. 'operating income 2019', 'total liabilities')",
                          required = true) String query) {

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
            if (vectorStore == null) {
                return "FinQA vector retrieval is unavailable because no VectorStore is configured.";
            }
            SearchRequest request = SearchRequest.builder()
                    .query(query)
                    .topK(3)
                    .filterExpression(new FilterExpressionBuilder()
                            .eq("source", "finqa")
                            .build())
                    .build();

            String result = vectorStore.similaritySearch(request)
                    .stream()
                    .map(doc -> {
                        Object id = doc.getMetadata().get("id");
                        Object question = doc.getMetadata().get("question");
                        StringBuilder sb = new StringBuilder();
                        sb.append("--- FinQA Document id=").append(id).append(" ---\n");
                        if (question != null) {
                            sb.append("Original question: ").append(question).append('\n');
                        }
                        sb.append(doc.getText());
                        return sb.toString();
                    })
                    .collect(Collectors.joining("\n\n"));

            meterRegistry.counter("mcp.tool.calls", "tool", "retrieve-finqa-context").increment();
            return result;
        } finally {
            sample.stop(meterRegistry.timer("mcp.tool.duration", "tool", "retrieve-finqa-context"));
        }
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

package com.example.finqa.tools;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.stream.Collectors;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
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
@ConditionalOnBean(VectorStore.class)
public class FinQARagTool {

    private final VectorStore vectorStore;
    private final MeterRegistry meterRegistry;

    public FinQARagTool(VectorStore vectorStore, MeterRegistry meterRegistry) {
        this.vectorStore = vectorStore;
        this.meterRegistry = meterRegistry;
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
}

package com.example.finqa;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Program-of-Thought RAG &amp; Math Orchestrator.
 *
 * <p>Exposes two MCP tool groups over Spring AI's Streamable HTTP transport:
 * <ul>
 *   <li>{@code FinQARagTool} — semantic retrieval over the FinQA dataset (Chroma vector store).</li>
 *   <li>{@code FinancialMathTools} — deterministic Java arithmetic the LLM calls after it
 *       extracts numbers from the RAG tool's output.</li>
 * </ul>
 */
@SpringBootApplication
public class QuantRagMcpApplication {

    public static void main(String[] args) {
        SpringApplication.run(QuantRagMcpApplication.class, args);
    }
}

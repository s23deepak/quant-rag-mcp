package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LlmAssistantIntentClassifier implements AssistantIntentClassifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(LlmAssistantIntentClassifier.class);

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final long timeoutMs;

    public LlmAssistantIntentClassifier(
            ObjectProvider<ChatClient.Builder> chatClientBuilderProvider,
            ObjectProvider<ChatModel> chatModelProvider,
            ObjectMapper objectMapper,
            @Value("${assistant.routing.llm.enabled:true}") boolean enabled,
            @Value("${assistant.routing.llm.timeout-ms:10000}") long timeoutMs) {
        ChatClient.Builder builder = chatClientBuilderProvider.getIfAvailable();
        ChatModel chatModel = chatModelProvider.getIfAvailable();
        this.chatClient = builder != null
                ? builder.build()
                : chatModel == null ? null : ChatClient.builder(chatModel).build();
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.timeoutMs = timeoutMs;
        LOGGER.info("LLM assistant routing initialized. enabled={}, chatClientAvailable={}, timeoutMs={}",
                enabled,
                this.chatClient != null,
                timeoutMs);
    }

    @Override
    public AssistantRouteDecision classify(String prompt) {
        if (!enabled || chatClient == null || prompt == null || prompt.isBlank()) {
            if (enabled && chatClient == null) {
                LOGGER.info("LLM assistant routing unavailable; no Spring AI ChatClient or ChatModel bean was found.");
            }
            return AssistantRouteDecision.unavailable("LLM routing is not available.");
        }

        try {
            String content = CompletableFuture.supplyAsync(() -> chatClient.prompt()
                    .system(systemPrompt())
                    .user(prompt)
                    .call()
                    .content())
                    .get(timeoutMs, TimeUnit.MILLISECONDS);
            return parseDecision(content);
        } catch (Exception ex) {
            LOGGER.info("LLM assistant routing unavailable; falling back to deterministic router. reason={}",
                    ex.getClass().getSimpleName());
            LOGGER.debug("LLM assistant routing failure details.", ex);
            return AssistantRouteDecision.unavailable("LLM routing failed: " + ex.getClass().getSimpleName());
        }
    }

    private AssistantRouteDecision parseDecision(String content) throws Exception {
        String json = extractJsonObject(content);
        JsonNode node = objectMapper.readTree(json);
        AssistantRouteDecision decision = new AssistantRouteDecision(
                text(node, "workflow"),
                text(node, "reason"),
                toolCalls(node.path("toolCalls")));
        return decision.routable()
                ? decision
                : AssistantRouteDecision.unavailable("LLM returned unsupported workflow.");
    }

    private String extractJsonObject(String content) {
        if (content == null) {
            throw new IllegalArgumentException("LLM returned no content.");
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("LLM did not return a JSON object.");
        }
        return content.substring(start, end + 1);
    }

    private String text(JsonNode node, String fieldName) {
        JsonNode field = node.get(fieldName);
        return field == null || field.isNull() ? null : field.asText();
    }

    private List<AssistantToolCallRequest> toolCalls(JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }
        List<AssistantToolCallRequest> calls = new ArrayList<>();
        for (JsonNode item : node) {
            String tool = text(item, "tool");
            JsonNode argumentsNode = item.path("arguments");
            Map<String, Object> arguments = argumentsNode.isObject()
                    ? objectMapper.convertValue(argumentsNode, new TypeReference<Map<String, Object>>() {})
                    : Map.of();
            calls.add(new AssistantToolCallRequest(tool, arguments));
        }
        return calls;
    }

    private String systemPrompt() {
        return """
                You classify user prompts for a financial assistant. Return JSON only.

                Valid response shape:
                {"workflow":"agent","reason":"short reason","toolCalls":[{"tool":"search-company-symbols","arguments":{"query":"Apple"}}]}

                The workflow value must be exactly one of these enum values:
                agent, research, calculation, unsupported.
                Never combine workflow values and never use "|" or "/" in the workflow field.

                Available tools:
                - search-company-symbols: resolves a company name or explicit ticker to a supported fundamentals symbol.

                For named-company or ticker fundamentals requests, include a search-company-symbols tool call
                with the user's company name or ticker exactly as the query. The model must not guess a ticker.
                The application will execute the tool call and use the tool result as the symbol source of truth.

                Choose agent when the user asks about a named public or synthetic company, ticker,
                external fundamentals, profitability over years, valuation metrics such as P/E ratio,
                or follow-up comparisons such as "compare this with Samsung", "what about Microsoft",
                or "compare P/E ratio".

                Choose research when the user supplies the financial statement numbers inside the
                prompt and asks for an analysis, trend, memo, or profitability explanation.

                Choose calculation when the user asks for a direct metric calculation from numbers
                supplied in the prompt.

                Choose unsupported only when the prompt is not a financial analysis request.
                Do not answer the user's question. Do not invent tickers. Do not calculate metrics.

                Examples:
                User: Analyze Apple profitability from 2021 to 2023
                Response: {"workflow":"agent","reason":"named company profitability over fiscal years","toolCalls":[{"tool":"search-company-symbols","arguments":{"query":"Apple"}}]}
                User: Compare this with Samsung
                Response: {"workflow":"agent","reason":"follow-up company comparison","toolCalls":[{"tool":"search-company-symbols","arguments":{"query":"Samsung"}}]}
                User: Compare P/E ratio
                Response: {"workflow":"agent","reason":"follow-up valuation comparison","toolCalls":[]}
                User: Calculate current ratio with current assets 300 and current liabilities 150
                Response: {"workflow":"calculation","reason":"direct metric calculation with supplied numbers","toolCalls":[]}
                """;
    }
}

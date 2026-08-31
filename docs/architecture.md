# QuantRAG MCP Architecture

## Current Architecture

```text
User / Browser UI
        |
        v
Static frontend
index.html + app.js + styles.css
        |
        | REST
        v
Spring Boot Web API
        |
        v
/api/assistant/chat
AssistantChatRouterService
        |
        |-----------------------------|-----------------------------|
        |                             |                             |
        v                             v                             v
PromptAnalysisService         ResearchCopilotService       AgentOrchestratorService
        |                             |                             |
        v                             v                             v
Metric detection              Research intent detection     Session memory + planning
Number extraction             Metric selection              Synthetic filing retrieval
Deterministic math            Period + number extraction     Value extraction
Answer formatting             Evidence tracking             Tool execution + evaluation
                              Evaluator pass                Analyst response composition
                              Analyst memo assembly
        |                             |                             |
        |-----------------------------|-----------------------------|
                                      v
                              FinancialMathTools
                    Deterministic Java calculations
                    exposed also as MCP tools
```

The browser uses `/api/assistant/chat` so users do not choose between internal
workflows. Direct REST endpoints (`/api/chat`, `/api/research`, and
`/api/agent/chat`) remain available for tests, demos, and API clients that want
one specific response contract.

## RAG / MCP Layer

```text
External MCP Client
Claude / GPT / Cursor / MCP Inspector
        |
        v
http://localhost:8080/mcp
Spring AI MCP Server
        |
        |-------------------------------|---------------------------|
        |                               |                           |
        v                               v                           v
FinQARagTool                    FinancialMathTools          MarketDataTool
retrieve-finqa-context          calculate-operating-margin   get-market-quote
        |                       calculate-debt-to-equity             |
        v                       calculate-current-ratio              v
Chroma Vector Store             calculate-quick-ratio        MarketDataProvider
        |                       calculate-roe                        |
        v                       calculate-percentage-change          v
FinQA documents                 calculate-eps                External quote source
embedded by Ollama              calculate-pe-ratio           latest available data
                                calculate-ebitda-margin
```

The default market data provider uses Yahoo Finance's no-key chart endpoint for
latest available quote data. The `MarketDataProvider` interface keeps the MCP
tool contract stable if the implementation is later replaced with a licensed
real-time provider.

## GraphQL Layer

```text
GraphQL Client / GraphiQL
        |
        v
POST /graphql
        |
        v
AnalysisGraphQlController
        |
        |-----------------------------|-----------------------------|
        v                             v                             v
analyzePrompt(prompt)          researchCopilot(prompt)       agentChat(sessionId, message)
        |                             |                             |
        v                             v                             v
PromptAnalysisService          ResearchCopilotService        AgentOrchestratorService
```

## Data Flow: Calculate Mode

```text
Prompt:
"Calculate current ratio with current assets 300 and current liabilities 150"

1. UI sends POST /api/assistant/chat.
2. AssistantChatRouterService routes the prompt to calculation.
3. PromptAnalysisService detects "current ratio".
4. Service extracts 300 and 150.
5. FinancialMathTools.calculateCurrentRatio(300, 150) runs the calculation.
6. API returns an AssistantChatResponse with `workflow=calculation`.
7. UI renders answer and calculation trace.
```

## Data Flow: Research Mode

```text
Prompt:
"Analyze profitability from 2018 to 2020 using operating margin..."

1. UI sends POST /api/assistant/chat.
2. AssistantChatRouterService routes the prompt to research.
3. ResearchCopilotService detects profitability trend intent.
4. Service selects operating margin.
5. Service extracts periods and metric inputs.
6. FinancialMathTools calculates each period.
7. FinancialMathTools calculates percentage change.
8. Service builds an analyst memo.
9. Evaluator checks:
   - metric calculated
   - deterministic tool traces exist
   - evidence exists
   - caveats/warnings captured
10. API returns an AssistantChatResponse with `workflow=research`.
11. UI renders memo, metric table, evaluator trace, and next actions.
```

## Data Flow: Agent Workflow

```text
Prompt:
"Analyze Acme Cloud Systems profitability from 2021 to 2023."

1. UI sends POST /api/assistant/chat with a stable browser session id.
2. AssistantChatRouterService routes supported synthetic company prompts to the agent.
3. AgentOrchestratorService loads or creates the agent session.
4. PlannerService builds retrieval, extraction, calculation, evaluation, and composition steps.
5. Synthetic filing tools retrieve evidence and extract values.
6. FinancialMathTools calculates operating margins and percentage change.
7. AgentEvaluatorService checks traceability and completeness.
8. API returns an AssistantChatResponse with `workflow=agent`.
9. UI renders the answer, plan, evidence, metrics, tool calls, and evaluator trace.
```

## Deployment Shape

```text
Local machine
        |
        |-- Spring Boot app :8080
        |     |-- REST
        |     |-- GraphQL
        |     |-- Static UI
        |     |-- MCP endpoint
        |
        |-- Chroma :8000
        |
        |-- Ollama :11434
```

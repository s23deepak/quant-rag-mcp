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
        v
LLM intent classifier (optional)
        |
        |-- optional symbol lookup requests --> CompanySymbolTool
        |-- routable decision -------------> selected workflow below
        |
        | unavailable or rejected
        |
        v
Deterministic routing fallback
shared FinancialPromptParser
        |
        |-----------------------------|-----------------------------|
        |                             |                             |
        v                             v                             v
PromptAnalysisService         ResearchCopilotService       AgentOrchestratorService
        |                             |                             |
        v                             v                             v
LLM calculation interpreter   Shared prompt parser          AgentSessionService
(optional)                    Metric selection              persisted session memory
        |                      Evidence + trace assembly              |
        v                      Evaluator + memo assembly              v
FinancialMathTools                                                PlannerService
deterministic calculation                                          |-- optional LLM planner
answer formatting                                                  |-- deterministic validation
                                                                    v
                                                           AgentCapabilityRegistry
                                                           allowed workflows/metrics
                                                                    |
                                                                    v
                                                           Real tool execution
                                                           symbol resolution / retrieval
                                                           statements / quotes / math
                                                                    |
                                                                    v
                                                           AgentEvaluatorService
                                                           AgentResponseComposer
```

The browser and tests use `/api/assistant/chat` as the single user-facing chat
endpoint. Chat clients do not choose internal workflows directly; the router
selects calculation, research, or agent execution and returns one consistent
`AssistantChatResponse` envelope. Separate demo and fundamentals REST endpoints
remain available for direct integration testing, and MCP clients use `/mcp`.

The agent workflow is capability-based. The optional LLM adapters interpret
natural language and session context; deterministic routing and planning rules
remain available when an adapter is disabled or unavailable. Java validates the
requested workflow, resolves data sources, executes tools, and performs
arithmetic.

```text
LLM responsibilities
        |
        |-- intent extraction
        |-- company extraction
        |-- metric extraction
        |-- year/period extraction
        |-- follow-up resolution, such as "that" or "Compare P/E ratio"

Java responsibilities
        |
        |-- capability validation
        |-- company/ticker resolution
        |-- provider access checks
        |-- tool execution
        |-- deterministic formulas
        |-- evidence, trace, and evaluator status
```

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

## Data Flow: Calculate Mode

```text
Prompt:
"Calculate current ratio with current assets 300 and current liabilities 150"

1. UI sends POST /api/assistant/chat.
2. AssistantChatRouterService routes the prompt to calculation.
3. PromptAnalysisService asks the optional LLM calculation interpreter for the metric and named inputs.
4. The LLM returns `current_ratio`, `currentAssets=300`, and `currentLiabilities=150`.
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
3. ResearchCopilotService uses FinancialPromptParser to detect profitability trend intent,
   periods, and numeric inputs.
4. Service selects operating margin.
5. Service selects the required metric inputs from the shared parse result.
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
2. AssistantChatRouterService routes supported company or valuation prompts to the agent.
3. AgentOrchestratorService loads or creates the agent session.
4. PlannerService requests an optional LlmAgentPromptPlanner JSON plan, then falls back to
   deterministic planning when it is unavailable.
5. PlannerService validates the selected capability through AgentCapabilityRegistry.
6. Tool steps perform real symbol resolution, retrieve evidence, extract values, fetch quotes
   when needed, and run deterministic calculations.
7. AgentEvaluatorService checks traceability and completeness.
8. API returns an AssistantChatResponse with `workflow=agent`.
9. UI renders the answer, plan, evidence, metrics, tool calls, and evaluator trace.
```

Current agent capabilities:

```text
profitability_trend_analysis
        |
        | metric: operating_margin
        | data: synthetic filings or external annual income statements
        v
retrieve evidence -> extract operating income/revenue -> calculate margins -> calculate percentage change

valuation_comparison
        |
        | metric: pe_ratio
        | data: latest market quote + annual EPS
        v
reuse/resolve companies -> get quote -> get fundamentals -> extract EPS -> calculate P/E
```

## Data Flow: Valuation Follow-Up

```text
Prior prompt:
"Compare Apple profitability with Microsoft from 2024 to 2026."

Follow-up prompt:
"Compare P/E ratio."

1. UI sends POST /api/assistant/chat with the same session id.
2. AssistantChatRouterService routes the prompt to the agent.
3. AgentOrchestratorService loads the previous session.
4. PlannerService gives prior AAPL/MSFT context to the optional LlmAgentPromptPlanner;
   the returned plan selects `workflow=valuation_comparison`, `metric=pe_ratio`, and
   `reusePriorCompanies=true`. Deterministic planning remains the fallback.
5. PlannerService validates `valuation_comparison -> pe_ratio` through
   AgentCapabilityRegistry.
6. PlannerService creates symbol-resolution, quote, fundamentals, extraction, calculation,
   comparison, evaluation, and composition steps for each company.
7. AgentOrchestratorService executes:
   - search-company-symbols
   - get-market-quote
   - get-financial-statements
   - extract-financial-values for EPS
   - calculate-pe-ratio
8. AgentEvaluatorService verifies evidence and deterministic calculation traces.
9. AgentResponseComposer returns a valuation-specific answer with P/E ratios.
```

## Deployment Shape

```text
Local machine
        |
        |-- Spring Boot app :8080
        |     |-- REST
        |     |-- Static UI
        |     |-- MCP endpoint
        |
        |-- Chroma :8000
        |
        |-- Ollama :11434
```

# Agentic Workflow Story Breakdown

## Goal

Build a working agentic financial research workflow over synthetic mini
financial filings before adding live data or production-quality document
ingestion.

The architecture should prove that the system can:

- maintain multi-turn session memory
- plan a financial research task
- retrieve relevant filing context
- extract structured financial values
- call deterministic math tools
- evaluate whether the answer is traceable
- return an analyst-style response with evidence and calculation trace

## Target Demo

```text
Turn 1:
Analyze Acme Cloud Systems profitability from 2021 to 2023.

Turn 2:
Compare that with Google.

Turn 3:
Which company improved operating margin the most?
```

Expected behavior:

1. The agent remembers Acme from turn 1.
2. The agent retrieves only missing Google context in turn 2.
3. The agent reuses prior calculations where possible.
4. The agent calculates margins and percentage changes with Java math tools.
5. The final answer includes evidence, extracted values, tool calls, and
   calculation trace.

## Target Architecture

```text
Browser UI
        |
        v
POST /api/agent/chat
        |
        v
AgentController
        |
        v
AgentSessionService
        |
        v
AgentOrchestratorService
        |
        |-------------------------------|
        |                               |
        v                               v
PlannerService                  ToolExecutionService
        |                               |
        v                               v
AgentPlan                       Local/MCP Tools
        |                               |
        |                               |-- retrieve-synthetic-filing-context
        |                               |-- extract-financial-values
        |                               |-- calculate-operating-margin
        |                               |-- calculate-percentage-change
        |
        v
AgentEvaluatorService
        |
        v
AgentResponseComposer
        |
        v
Research answer + evidence + trace + updated memory
```

## Status Summary

Current implementation status:

- Story 1: Complete
- Story 2: Complete
- Story 3: Complete
- Story 4: Complete
- Story 5: Complete
- Story 6: Complete
- Story 7: Complete, implemented inside `AgentOrchestratorService`
- Story 8: Complete
- Story 9: Complete
- Story 10: Complete
- Story 11: Complete
- Story 12: Complete

Known gap:

- No known open gap for the synthetic filing workflow.

## Story 1: Synthetic Filing Dataset

Status: Complete.

As a developer, I want a small synthetic financial filing dataset so the agent
workflow can be tested without depending on messy external data.

### Scope

- Add `data/synthetic-filings/filings.json`.
- Include four companies:
  - Acme Cloud Systems (`ACME`)
  - BetaRetail Holdings (`BETA`)
  - Northwind Industrial (`NWIN`)
  - Alphabet Inc. / Google (`GOOG`)
- Include fiscal years 2021, 2022, and 2023.
- Include one annual report record per company/year.
- Include narrative text plus structured facts.

### Example Record

```json
{
  "docId": "GOOG-2023-ANNUAL",
  "company": "Alphabet Inc.",
  "ticker": "GOOG",
  "fiscalYear": 2023,
  "documentType": "annual_report",
  "text": "Alphabet Inc. reported net sales of 307400.0 million in fiscal 2023. Operating income was 84290.0 million. Net income was 73790.0 million. Shareholder equity was 283400.0 million. Weighted average shares were 12460.0 million.",
  "facts": {
    "netSales": 307400.0,
    "operatingIncome": 84290.0,
    "netIncome": 73790.0,
    "shareholderEquity": 283400.0,
    "weightedAverageShares": 12460.0
  }
}
```

### Acceptance Criteria

- The dataset is checked into the repo.
- Each record has stable metadata: `docId`, `company`, `ticker`,
  `fiscalYear`, and `documentType`.
- Each record contains enough values to calculate operating margin, ROE, EPS,
  and year-over-year changes.
- Unit tests validate the dataset can be parsed.

### Implementation Notes

- Implemented in `data/synthetic-filings/filings.json`.
- Current dataset contains 12 filings: ACME, BETA, NWIN, and GOOG for
  2021-2023.
- Tests cover dataset parsing and Google alias retrieval.

## Story 2: Synthetic Filing Loader

Status: Complete.

As the application, I want to load synthetic filings so they can be retrieved
through the same retrieval path as other financial context.

### Scope

- Add a synthetic filing model.
- Add a loader service for `data/synthetic-filings/filings.json`.
- Convert each filing into a Spring AI document.
- Preserve metadata for filtering and citations.
- Store the document text in Chroma.

### Acceptance Criteria

- Synthetic filings are embedded during startup or through a controlled loader.
- Metadata is available on retrieved documents.
- Loader tests verify all synthetic annual report records are indexed.
- Existing FinQA loading behavior is not broken.

### Implementation Notes

- Implemented a repository-backed JSON loader through
  `SyntheticFilingRepository`.
- The agent workflow can retrieve synthetic filings from this repository.
- Implemented Chroma indexing through `SyntheticFilingVectorStoreLoader`.
- Each synthetic filing is converted into a Spring AI `Document` with the
  filing `docId` as the document id and citation/filter metadata including
  `docId`, `company`, `ticker`, `fiscalYear`, `documentType`, `source`, and
  flattened `fact_*` values.
- Startup ingestion is controlled by `synthetic-filings.ingest.enabled` and
  `synthetic-filings.ingest.batch-size`.
- Loader tests verify all 12 annual report records are indexed without
  requiring a live Chroma instance.

## Story 3: Retrieval Tool For Synthetic Filings

Status: Complete.

As an agent, I want a retrieval tool scoped to synthetic filings so I can fetch
company/year evidence before extracting values.

### Scope

- Add `retrieve-synthetic-filing-context`.
- Inputs:
  - `query`
  - optional `ticker`
  - optional `company`
  - optional `startYear`
  - optional `endYear`
  - optional `documentType`
- Output:
  - matching snippets
  - `docId`
  - company
  - ticker
  - fiscal year
  - document type

### Acceptance Criteria

- A query for `ACME operating income 2023` returns the ACME 2023 filing.
- A query with a year range returns records for every matching year.
- The output is traceable enough for citations.
- Tool-call metrics are recorded consistently with existing MCP tools.

### Implementation Notes

- Implemented through `SyntheticFilingRetrievalTool`.
- Exposes `retrieve-synthetic-filing-context`.
- Supports ACME, BETA, NWIN, and GOOG/Google/Alphabet matching.
- Uses the configured Spring AI `VectorStore` when available, scoped by
  `source=synthetic-filings` and matched `docId` metadata filters.
- Falls back to repository-backed retrieval when no vector store is available
  or when the vector store has not returned indexed synthetic filing documents.

## Story 4: Financial Value Extraction Tool

Status: Complete.

As an agent, I want a structured extraction tool so retrieved filing text can be
converted into typed financial values before calculation.

### Scope

- Add `extract-financial-values`.
- Inputs:
  - evidence snippets
  - requested fields, such as `operatingIncome` and `netSales`
  - optional grouping fields, such as `ticker` and `fiscalYear`
- Output:
  - one extracted value per field/company/year
  - source `docId`
  - source text span or snippet
  - extraction status

### Acceptance Criteria

- The tool extracts operating income and net sales for ACME 2021-2023.
- Missing values are represented explicitly instead of guessed.
- Extracted values preserve their source `docId`.
- Tests cover successful extraction and missing-field behavior.

### Implementation Notes

- Implemented through `SyntheticFinancialValueExtractionTool`.
- Uses synthetic filing `facts` as deterministic extraction ground truth.
- Missing fields return `status: missing` instead of guessed values.

## Story 5: Agent Session State

Status: Complete.

As a user, I want the agent to remember earlier turns so I can ask follow-up
questions without restating all context.

### Scope

- Add `AgentSession`.
- Add `AgentMemory`.
- Add `AgentSessionService`.
- Store:
  - session id
  - messages
  - detected entities
  - selected metrics
  - evidence
  - extracted values
  - tool calls
  - calculation traces
  - latest answer

### Acceptance Criteria

- A second request with the same `sessionId` can access prior entities and
  calculations.
- A request with a new `sessionId` starts from empty memory.
- Session state is serializable for logs/tests.
- Session state persists across application restarts.

### Implementation Notes

- Implemented through `AgentSession`, `AgentSessionSnapshot`, and
  `AgentSessionService`.
- Sessions are persisted as local JSON snapshots under `data/agent-sessions`
  by default.
- User and assistant conversation turns are also recorded in Spring AI
  `ChatMemory`, keyed by the same `sessionId`, so the project demonstrates
  Spring AI conversation memory while keeping `AgentSession` as the financial
  audit store.
- Tests verify session reload after simulated service restart.

## Story 6: Planner Service

Status: Complete.

As an agent, I want to convert the user prompt and memory into executable steps.

### Scope

- Add `PlannerService`.
- Support profitability trend analysis first.
- Produce plan steps such as:
  - retrieve context
  - extract values
  - calculate metric
  - calculate trend
  - compare entities
  - compose answer
- Use current memory to avoid unnecessary work.

### Acceptance Criteria

- The prompt `Analyze Acme profitability from 2021 to 2023` creates retrieval,
  extraction, calculation, trend, and response steps.
- The follow-up `Compare that with Google` carries Acme forward from memory and
  adds GOOG.
- The planner marks reusable prior work rather than repeating every step.
- Unsupported prompts return a clear `unsupported` plan.

### Implementation Notes

- Implemented through `PlannerService`.
- Supports first-turn profitability prompts, explicit comparisons, and short
  company follow-ups such as `Google`.
- Fixed stale-memory behavior: unsupported companies such as Tesla return
  `unsupported` instead of reusing previous companies.

## Story 7: Tool Execution Loop

Status: Complete.

As an agent, I want to execute plan steps through tools so the workflow is
actually agentic instead of one fixed endpoint path.

### Scope

- Add `ToolExecutionService`.
- Add a tool registry abstraction for local tools.
- Execute steps in order.
- Update agent memory after each tool call.
- Continue until the plan is complete or blocked.

### Acceptance Criteria

- Retrieval steps call `retrieve-synthetic-filing-context`.
- Extraction steps call `extract-financial-values`.
- Calculation steps call existing `FinancialMathTools`.
- Each tool call is stored with inputs, outputs, status, and duration.
- The executor stops with a useful warning if a required value is missing.

### Implementation Notes

- Implemented inside `AgentOrchestratorService`.
- Retrieval, extraction, and deterministic math calls are recorded as tool
  calls.
- Reused work is marked in the plan when session memory already contains the
  evidence, values, and metrics.

## Story 8: Agent Evaluator

Status: Complete.

As a user, I want the agent to verify the answer was produced from tools and
evidence before returning it.

### Scope

- Add `AgentEvaluatorService`.
- Check:
  - plan completed
  - required evidence exists
  - required values were extracted
  - every calculated metric used a deterministic math tool
  - final answer avoids unsupported investment advice

### Acceptance Criteria

- Complete runs return `passed`.
- Runs with missing values return `warning` or `needs_input`.
- Runs with calculations not tied to tool calls return `failed`.
- Evaluator output is included in the API response.

### Implementation Notes

- Implemented through `AgentEvaluatorService`.
- Evaluates retrieved evidence, extracted values, metrics, and calculation
  trace.
- Fixed reused-session behavior so persisted calculation traces satisfy the
  evaluator.

## Story 9: Agent Chat API

Status: Complete.

As a frontend client, I want one chat endpoint for the agent workflow.

### Scope

- Add `POST /api/agent/chat`.
- Request fields:
  - `sessionId`
  - `message`
- Response fields:
  - `sessionId`
  - `status`
  - `answer`
  - `intent`
  - `plan`
  - `evidence`
  - `extractedValues`
  - `toolCalls`
  - `calculationTrace`
  - `evaluation`
  - `nextActions`

### Acceptance Criteria

- The endpoint handles a first-turn profitability analysis.
- The endpoint handles a follow-up comparison in the same session.
- The endpoint returns structured trace data, not just prose.
- Controller tests cover first-turn and follow-up behavior.

### Implementation Notes

- Implemented through `AgentController`.
- Endpoint: `POST /api/agent/chat`.
- E2E tested first-turn ACME analysis, Google follow-up, persisted-session
  reload, and unsupported Tesla behavior.

## Story 10: Unified UI Agent Routing

Status: Complete.

As a user, I want to try the agent workflow in the browser and inspect how it
planned, used tools, and remembered context.

### Scope

- Route company and follow-up prompts from the existing UI to the agent workflow.
- Keep the session id auto-generated and persisted by the browser.
- Show:
  - final answer
  - plan steps
  - retrieved evidence
  - extracted values
  - calculation trace
  - evaluator result
- Keep calculation and research prompts working through the same prompt box.

### Acceptance Criteria

- A user can run the target three-turn demo from the browser.
- The UI visibly shows which tools were called.
- Follow-up questions reuse the same session.
- Existing UI tests continue to pass or are updated.

### Implementation Notes

- Implemented in `src/main/resources/static/index.html`, `app.js`, and
  `styles.css`.
- The UI calls `/api/assistant/chat`; `AssistantChatRouterService` routes
  requests to calculation, research, or agent workflows.
- The browser keeps a session id and shows plan, evidence, tools, metrics, and
  evaluator output.

## Story 11: GraphQL Agent Query

Status: Complete.

As a typed API client, I want access to the agent workflow through GraphQL.

### Scope

- Extend the GraphQL schema with an agent chat operation.
- Reuse the same orchestrator as REST.
- Expose trace fields in typed GraphQL response objects.

### Acceptance Criteria

- GraphiQL can execute a first-turn agent chat request.
- GraphiQL can execute a follow-up request with the same session id.
- GraphQL and REST return equivalent workflow information.

### Implementation Notes

- Implemented `agentChat(sessionId, message)` in the GraphQL schema.
- Added GraphQL response wrappers for tool-call summaries.
- Controller tests cover the GraphQL agent path.

## Story 12: Demo Script And Validation

Status: Complete.

As a developer, I want a repeatable demo script so the agentic workflow can be
validated quickly.

### Scope

- Add documented demo prompts.
- Add expected high-level behavior for each prompt.
- Add automated tests for the three-turn target demo.
- Add README documentation for the synthetic workflow.

### Acceptance Criteria

- `mvn test` validates the synthetic dataset, planner, executor, evaluator, and
  API.
- README includes a short section for the agentic synthetic filing workflow.
- A developer can run the app and reproduce the demo locally.

### Implementation Notes

- README includes REST and GraphQL examples.
- Test suite validates dataset, planner, executor/orchestrator, evaluator,
  API, GraphQL, persistence, and Google follow-up behavior.
- Latest validation: `mvn test` passed with 37 tests.

## Suggested Delivery Order

1. Synthetic Filing Dataset
2. Synthetic Filing Loader
3. Retrieval Tool For Synthetic Filings
4. Financial Value Extraction Tool
5. Agent Session State
6. Planner Service
7. Tool Execution Loop
8. Agent Evaluator
9. Agent Chat API
10. UI Agent Mode
11. GraphQL Agent Query
12. Demo Script And Validation

## First Milestone

The first milestone should end when this works:

```text
POST /api/agent/chat
{
  "sessionId": "demo-001",
  "message": "Analyze Acme Cloud Systems profitability from 2021 to 2023."
}
```

The response should include:

- an analyst memo
- operating margin for each year
- percentage change from 2021 to 2023
- source `docId` values
- extracted financial values
- deterministic math tool traces
- evaluator status

## Second Milestone

The second milestone should end when this works after the first request:

```text
POST /api/agent/chat
{
  "sessionId": "demo-001",
  "message": "Compare that with Google."
}
```

The response should:

- remember Acme from the previous turn
- retrieve Google filings
- calculate Google metrics
- compare Acme and Google
- show reused context from the previous turn
- preserve the full trace

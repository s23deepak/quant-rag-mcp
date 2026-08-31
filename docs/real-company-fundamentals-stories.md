# Real Company Fundamentals Story Breakdown

## Goal

Extend the assistant beyond the checked-in synthetic filing dataset so prompts
such as:

```text
Analyze Audi profitability from 2021 to 2023.
Analyze Apple profitability from 2021 to 2023.
Compare Audi with BMW.
```

can be answered from real company fundamentals when a configured data source can
provide the required annual income statement fields.

The implementation should preserve the project's core guarantee:

- retrieve or load traceable source data
- extract structured financial values without guessing
- run deterministic Java math tools for calculations
- return an analyst-style answer with evidence, tool calls, calculation trace,
  evaluator status, and clear warnings when data is unavailable

## Provider Decision

The existing `get-market-quote` tool is not enough for profitability analysis.
It retrieves latest quote data only: symbol, price, currency, timestamp,
freshness, status, and message.

For this slice, add a new fundamentals provider contract instead of expanding
the quote provider contract.

Recommended first provider:

- Financial Modeling Prep (FMP), because it has a direct income statement API
  for public companies and returns standardized fields such as revenue,
  operating income, net income, EBITDA, EPS, fiscal date, currency, and symbol.

Viable alternate provider:

- Alpha Vantage, because its `INCOME_STATEMENT` endpoint returns annual and
  quarterly income statements with normalized SEC taxonomy fields.

Use Yahoo fundamentals only as a later experimental provider. Yahoo's public
fundamentals endpoints are unofficial and more brittle than a documented
fundamentals API.

Audi-specific caveat:

- Audi is not a clean U.S.-style ticker lookup. It publishes official annual
  reports and fact packs, but a general stock fundamentals API may not return
  Audi Group rows directly. The system should report this clearly instead of
  pretending quote data can answer profitability.

## Target Architecture

```text
Browser UI
        |
        v
POST /api/assistant/chat
        |
        v
AssistantChatRouterService
        |
        v
AgentOrchestratorService
        |
        |-------------------------------------|
        |                                     |
        v                                     v
PlannerService                         Tool execution
        |                                     |
        |                                     |-- retrieve-synthetic-filing-context
        |                                     |-- search-company-symbols
        |                                     |-- get-financial-statements
        |                                     |-- calculate-operating-margin
        |                                     |-- calculate-percentage-change
        v                                     |
AgentPlan -----------------------------------|
        |
        v
AgentEvaluatorService
        |
        v
AgentResponseComposer
```

## Response Contract Extensions

Keep the existing `AgentChatResponse` shape stable. Add real-company data into
the same concepts already used by the synthetic workflow:

- `evidence`: source records for annual income statements, tagged with provider,
  symbol, company, fiscal year, currency, and source URL when available
- `extractedValues`: revenue/net sales, operating income, net income, EBITDA,
  EPS, and other supported line items
- `metrics`: calculated operating margin and percentage changes
- `toolCalls`: symbol search, financial statement retrieval, deterministic
  calculations
- `calculationTrace`: formula, inputs, and result
- `evaluation`: data coverage, traceability, and warnings

If a provider does not cover the company or year range, return `unsupported` or
`needs_input` with the missing company, symbol, provider, and fields.

## Story 1: Fundamentals Domain Model And Provider Contract

Status: Planned.

As the application, I want a provider-neutral model for real company financial
statements so agent logic does not depend on one vendor's JSON shape.

### Scope

- Add `FinancialStatementProvider`.
- Add model records:
  - `CompanySymbolMatch`
  - `FinancialStatementRequest`
  - `FinancialStatementRow`
  - `FinancialStatementResult`
  - `FinancialStatementField`
- Support annual income statement rows first.
- Normalize these fields when present:
  - `revenue`
  - `netSales`
  - `operatingIncome`
  - `netIncome`
  - `ebitda`
  - `eps`
- Preserve source metadata:
  - provider
  - company name
  - symbol
  - exchange, when available
  - fiscal year
  - fiscal date
  - reported currency
  - source URL or endpoint label
  - status and message

### Acceptance Criteria

- Provider result can represent success, missing symbol, missing years, missing
  fields, provider error, and disabled provider.
- Rows are sorted by fiscal year ascending before they reach the agent.
- Numeric fields are nullable; missing values are never replaced with zero.
- Unit tests cover model construction and status handling.

### Implementation Notes

- Put provider-neutral classes under `com.example.finqa.external`.
- Keep the existing `MarketDataProvider` and `MarketQuote` unchanged.
- Do not expose API keys in responses, logs, exceptions, tests, or snapshots.

## Story 2: FMP Fundamentals Provider

Status: Planned.

As the application, I want to fetch annual income statements from FMP so common
public-company profitability prompts can use real fundamentals.

### Scope

- Add `FmpFinancialStatementProvider`.
- Configure:
  - `fundamentals.provider=fmp`
  - `fundamentals.fmp.base-url=https://financialmodelingprep.com/stable`
  - `fundamentals.fmp.api-key=${FMP_API_KEY:}`
  - `fundamentals.timeout-ms`
- Implement annual income statement lookup:
  - `GET /income-statement?symbol={symbol}&period=annual&limit={limit}`
- Map FMP fields into `FinancialStatementRow`.
- Return a disabled/needs-key result when `FMP_API_KEY` is blank.
- Record metrics:
  - `fundamentals.provider.calls`
  - `fundamentals.provider.duration`
  - tags: provider, endpoint, status

### Acceptance Criteria

- With a fixture response, `AAPL` rows map revenue, operating income, net
  income, EBITDA, EPS, fiscal date, fiscal year, currency, and source metadata.
- Provider filters rows to the requested year range.
- Empty response returns a clear unavailable result.
- 401/403 responses return a needs-key or unauthorized result without leaking
  the configured key.
- Non-2xx and parse errors return provider-error results with concise messages.
- Tests are fixture-driven and do not require network access.

### Implementation Notes

- Use `RestClient`, matching the existing Yahoo and Stooq provider style.
- Keep live provider tests opt-in only, behind a profile or disabled tag.
- Use `ObjectMapper` and `JsonNode` for resilient parsing.

## Story 3: Company Symbol Search

Status: Planned.

As a user, I want to ask for a company by name, not only by ticker, so prompts
like `Analyze Apple profitability...` and `Analyze Audi profitability...` can
be resolved safely.

### Scope

- Add `CompanySymbolResolver`.
- Resolution order:
  - explicit ticker in prompt
  - synthetic repository alias
  - provider symbol search, when configured
  - known manual aliases
- Add optional manual aliases in configuration:
  - `fundamentals.aliases.apple=AAPL`
  - `fundamentals.aliases.google=GOOG`
  - `fundamentals.aliases.microsoft=MSFT`
- Support ambiguous search results by returning candidates instead of guessing.
- Add `search-company-symbols` MCP tool for external clients.

### Acceptance Criteria

- `Apple` resolves to `AAPL` in tests.
- `Google` continues to work for the synthetic workflow and can also resolve to
  `GOOG` for real fundamentals when the real-company path is selected.
- Unknown company returns candidates or a clear unsupported message.
- Ambiguous names ask for clarification and include the top candidates.
- Audi does not silently map to an unrelated quote ticker.

### Implementation Notes

- Start with deterministic aliases and provider search fixtures.
- Defer fuzzy matching until there are tests around false positives.
- Prefer precision over coverage. A wrong symbol is worse than asking for a
  ticker.

## Story 4: `get-financial-statements` MCP Tool

Status: Planned.

As an agent or MCP client, I want a tool that returns traceable income statement
rows for a company and year range.

### Scope

- Add `FinancialStatementTool`.
- Expose MCP tool:
  - name: `get-financial-statements`
  - inputs:
    - `symbol`
    - optional `company`
    - optional `startYear`
    - optional `endYear`
    - optional `statementType`, default `income_statement`
    - optional `period`, default `annual`
  - output:
    - normalized statement rows
    - missing fields
    - provider/source metadata
    - status and message
- Add direct REST endpoint for manual testing:
  - `GET /api/fundamentals/statements?symbol=AAPL&startYear=2021&endYear=2023`

### Acceptance Criteria

- Tool returns annual rows for a fixture-backed provider.
- Tool response is stable enough for UI and GraphQL to consume later.
- Missing provider key returns `needs_configuration`.
- Missing fields are listed per year.
- Metrics are recorded consistently with existing MCP tools.

### Implementation Notes

- Keep this tool read-only.
- Do not compute ratios inside the provider. Calculations remain in
  `FinancialMathTools`.
- Add controller tests with mocked provider results.

## Story 5: Real Fundamentals Evidence And Extraction Adapter

Status: Planned.

As the agent, I want real fundamentals rows to flow through the same evidence
and extracted-value concepts used by synthetic filings.

### Scope

- Add an adapter from `FinancialStatementRow` to agent evidence.
- Add a real-company value extraction path that maps provider-normalized rows to
  `ExtractedFinancialValue`.
- Add source type values:
  - `synthetic-filings`
  - `external-fundamentals`
- Include provider source details in snippets, for example:
  - `FMP income statement AAPL FY2023: revenue=..., operatingIncome=...`
- Track missing field values explicitly.

### Acceptance Criteria

- Real fundamentals rows create evidence records for each fiscal year.
- Operating margin inputs use `operatingIncome` and `revenue` or `netSales`.
- Missing revenue or operating income blocks calculation for that year.
- Evidence includes provider, symbol, fiscal year, currency, and source label.
- Agent snapshots preserve enough information to audit the answer after reload.

### Implementation Notes

- Reuse `ExtractedFinancialValue` if possible; add a new generalized evidence
  type only if the synthetic-specific record becomes too awkward.
- Keep old synthetic tests passing unchanged.

## Story 6: Planner Routing For Real Company Prompts

Status: Planned.

As a user, I want unsupported synthetic-company prompts to use real fundamentals
when a provider is configured.

### Scope

- Extend `AssistantChatRouterService` and `PlannerService`.
- Route prompts with company name, profitability intent, year range, and no
  prompt-supplied numbers to the agent workflow.
- Planner selects data source:
  - synthetic when company is in synthetic dataset
  - external fundamentals when provider can resolve the company/symbol
  - clarification when symbol is ambiguous
  - unsupported/needs-configuration when provider is disabled
- Add plan steps:
  - `resolve-symbol`
  - `retrieve-financial-statements`
  - `extract-financial-values`
  - `calculate`
  - `compare`
  - `evaluate`
  - `compose`

### Acceptance Criteria

- `Analyze Apple profitability from 2021 to 2023` plans external fundamentals
  retrieval when `AAPL` can be resolved.
- `Analyze Audi profitability from 2021 to 2023` returns a provider-aware
  result:
  - if Audi can be resolved and statements are available, calculate it
  - if not, say the provider could not resolve or cover Audi
- Existing synthetic prompts still use synthetic filings.
- Prompt-supplied numeric research prompts still use the research workflow.
- Ambiguous prompts return `needs_input`, not an arbitrary ticker.

### Implementation Notes

- Keep routing deterministic and test it heavily.
- Treat provider-disabled as a configuration issue, not as “company
  unsupported.”

## Story 7: Tool Execution For Real Fundamentals

Status: Planned.

As the agent, I want to execute real-company fundamentals plans through tools
and store the result in session memory.

### Scope

- Extend `AgentOrchestratorService` to execute:
  - `resolve-symbol`
  - `retrieve-financial-statements`
  - real extraction from statement rows
- Store resolved symbols in `AgentSession`.
- Store real-company evidence and extracted values in `AgentSession`.
- Reuse prior statement rows and calculations for follow-up turns.
- Keep deterministic margin and percentage-change calculation logic shared with
  the synthetic path.

### Acceptance Criteria

- First turn retrieves statements, extracts values, calculates annual operating
  margin, and calculates period change.
- Follow-up comparison reuses previous company data and retrieves only missing
  company data.
- Session reload preserves resolved symbols, real evidence, extracted values,
  metrics, and traces.
- Tool calls include provider, symbol, year range, status, and duration.

### Implementation Notes

- This may be the right time to extract a small `ToolExecutionService`, because
  `AgentOrchestratorService` already contains synthetic execution logic.
- Avoid a broad refactor until the real path has tests that justify it.

## Story 8: Evaluation And Guardrails For External Data

Status: Planned.

As a user, I want the assistant to distinguish complete real-data answers from
partial or unavailable provider results.

### Scope

- Extend `AgentEvaluatorService`.
- Check:
  - symbol resolution confidence
  - provider was configured
  - rows exist for requested years
  - required fields exist for every calculated year
  - calculations use deterministic tools
  - answer includes source/provider labels
  - no unsupported investment recommendation language
- Add warnings for:
  - partial year coverage
  - missing line items
  - provider delay/staleness
  - currency mismatch in comparisons
  - mixed data sources

### Acceptance Criteria

- Complete `AAPL` fixture run returns `passed`.
- Missing one year returns `partial` with year-specific warnings.
- Missing operating income returns `needs_input` or `partial` and skips that
  year's calculation.
- Mixed-currency comparison warns before comparing margins.
- Provider errors surface as warnings without stack traces.

### Implementation Notes

- Prefer machine-checkable warnings over prose-only caveats.
- Keep the final answer concise, but keep the trace detailed.

## Story 9: Response Composer For Real Companies

Status: Planned.

As a user, I want the final answer to explain profitability trends from real
fundamentals clearly and cite the data source.

### Scope

- Extend `AgentResponseComposer`.
- Compose:
  - single-company operating margin trend
  - multi-company comparison
  - unsupported provider coverage result
  - provider-not-configured result
  - ambiguous symbol clarification
- Include units and currency where relevant.
- Include provider/source label in the answer or trace.

### Acceptance Criteria

- Single-company answer includes first year, last year, margin values, and
  percentage change.
- Comparison answer identifies which company improved operating margin the most.
- Partial answers explicitly say which years or fields were missing.
- Provider-not-configured answer tells the developer which env var is required.
- No answer implies investment advice.

### Implementation Notes

- Keep detailed evidence in the trace, not in long prose.
- Do not show raw provider payloads in the UI.

## Story 10: UI Trace For Real Fundamentals

Status: Planned.

As a user, I want the browser UI to show that real-company answers came from an
external fundamentals source, not synthetic data.

### Scope

- Add source labels to the agent trace:
  - synthetic filings
  - FMP
  - Alpha Vantage
  - official publication, later
- Show provider status and warnings.
- Show missing fields/year coverage when present.
- Keep the existing single prompt box.
- Do not add a user-facing mode selector.

### Acceptance Criteria

- Real fundamentals responses render without breaking calculation or synthetic
  agent responses.
- Unsupported company/provider messages are visible and concise.
- Tool trace identifies `search-company-symbols` and
  `get-financial-statements`.
- Tables remain readable on mobile.

### Implementation Notes

- Reuse the current metric table and trace components.
- Add defensive rendering for nullable fields.

## Story 11: GraphQL Support

Status: Planned.

As a typed API client, I want access to financial statement lookup and
real-company agent results through GraphQL.

### Scope

- Add GraphQL query:
  - `financialStatements(symbol, startYear, endYear)`
- Expose normalized rows and status fields.
- Ensure `agentChat` can return real-company evidence and metrics through the
  existing response shape.

### Acceptance Criteria

- GraphiQL can query fixture-backed financial statements.
- GraphQL schema exposes provider/source metadata.
- Existing GraphQL tests still pass.
- New tests cover success, provider-disabled, and missing-data responses.

### Implementation Notes

- Do not expose API keys or full request URLs with secrets.
- Keep GraphQL field names provider-neutral.

## Story 12: Configuration, Secrets, And Deployment Checks

Status: Planned.

As a developer, I want real fundamentals to be safe to configure locally and in
containers without leaking secrets.

### Scope

- Add properties to `application.yml`.
- Add README setup for FMP and/or Alpha Vantage.
- Update Docker documentation for passing API keys through environment
  variables.
- Add startup logging that reports provider enabled/disabled without printing
  secrets.
- Add actuator/health detail for fundamentals provider configuration.

### Acceptance Criteria

- App starts without `FMP_API_KEY`; real fundamentals return
  `needs_configuration`.
- App starts with `FMP_API_KEY`; provider is marked enabled.
- Docker Compose can pass the key from environment.
- Tests verify blank-key behavior.
- No key appears in logs, responses, snapshots, or test output.

### Implementation Notes

- Do not check `.env` files into git.
- Keep local development functional without external provider credentials.

## Story 13: Official Publication Ingestion For Audi-Like Companies

Status: Planned.

As a user, I want company prompts like Audi to work even when the company is not
well covered by ticker-based fundamentals APIs.

### Scope

- Add an official-publication ingestion path for selected companies.
- Start with checked-in fixture extraction, not live scraping.
- Support Audi annual reports or fact packs for 2021-2023.
- Normalize rows into the same `FinancialStatementRow` contract.
- Preserve document/source URLs and publication labels.

### Acceptance Criteria

- Audi 2021-2023 fixture rows can calculate operating margin.
- Source evidence points to Audi financial publications or annual reports.
- Missing official publication files return clear setup guidance.
- The agent can compare an official-publication company with a provider-backed
  ticker company and warn about mixed sources.

### Implementation Notes

- Use official reports/fact packs for Audi before relying on an unofficial
  ticker mapping.
- This story should follow the provider abstraction stories so it reuses the
  same agent and UI path.

## Suggested Delivery Order

1. Story 1: Fundamentals Domain Model And Provider Contract
2. Story 2: FMP Fundamentals Provider
3. Story 4: `get-financial-statements` MCP Tool
4. Story 6: Planner Routing For Real Company Prompts
5. Story 5: Real Fundamentals Evidence And Extraction Adapter
6. Story 7: Tool Execution For Real Fundamentals
7. Story 8: Evaluation And Guardrails For External Data
8. Story 9: Response Composer For Real Companies
9. Story 10: UI Trace For Real Fundamentals
10. Story 11: GraphQL Support
11. Story 12: Configuration, Secrets, And Deployment Checks
12. Story 3: Company Symbol Search
13. Story 13: Official Publication Ingestion For Audi-Like Companies

Symbol search can move earlier if the first milestone must support company
names instead of explicit tickers. For a faster first cut, require ticker input
for real fundamentals and add name resolution after the provider path is stable.

## First Milestone

The first milestone should end when this works with a fixture-backed provider:

```text
POST /api/assistant/chat
{
  "sessionId": "real-demo-001",
  "prompt": "Analyze AAPL profitability from 2021 to 2023."
}
```

Expected behavior:

- Router selects the agent workflow.
- Planner selects external fundamentals.
- Tool execution retrieves annual income statements for AAPL.
- Agent extracts revenue and operating income for 2021, 2022, and 2023.
- Java math tools calculate operating margin for each year.
- Java math tools calculate percentage change from 2021 to 2023.
- Response includes source/provider metadata, tool calls, calculation trace, and
  evaluator status.

## Second Milestone

The second milestone should end when this works after the first request:

```text
POST /api/assistant/chat
{
  "sessionId": "real-demo-001",
  "prompt": "Compare that with MSFT."
}
```

Expected behavior:

- Agent reuses prior AAPL evidence, extracted values, and metrics.
- Agent retrieves only MSFT fundamentals.
- Agent calculates MSFT operating margins and trend.
- Agent compares AAPL and MSFT on operating margin improvement.
- Response includes reused plan steps and complete trace.

## Third Milestone

The third milestone should define Audi behavior explicitly:

```text
POST /api/assistant/chat
{
  "sessionId": "real-demo-002",
  "prompt": "Analyze Audi profitability from 2021 to 2023."
}
```

Acceptable outcomes:

- If official Audi publication fixtures are installed, calculate Audi operating
  margin from those rows.
- If no official Audi source is configured, return a clear unavailable result:
  `Audi requires official-publication data or a configured fundamentals symbol;
  no supported source is currently configured.`

Unacceptable outcome:

- Calling the latest quote endpoint and presenting quote data as profitability
  evidence.


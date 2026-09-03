# QuantRAG MCP

A **Program-of-Thought** (PoT) financial reasoning orchestrator exposed as an
**MCP server** over **Streamable HTTP**. The LLM orchestrates between:

1. **RAG retrieval** — semantic search over the [FinQA](https://huggingface.co/datasets/fin-q-a/finqa) dataset stored in Chroma.
2. **Number extraction** — the LLM reads the retrieved filing text and pulls out the numbers.
3. **Deterministic math** — plain Java methods do the arithmetic so the LLM never hallucinates arithmetic.

Built with **Spring Boot 4.0 + Spring AI 2.0.0 + Chroma + Ollama + MCP WebMVC**. Runs fully local by default, with an optional Wafer Pass hosted-inference profile.

## Current scope and safety boundary

This is an MVP for local development and controlled demonstrations, not a
multi-tenant production service. It has no application authentication,
authorization, rate limiting, or managed durable session store. Put it behind
an authenticated gateway before exposing it outside a trusted network.

The default Actuator exposure is limited to `health` and `info`, and health
details are hidden. Operators can explicitly expose additional endpoints with
the `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE` and
`MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS` environment variables.

---

## Spring AI Features Used

This project intentionally uses Spring AI as the integration layer for the
agentic workflow:

| Spring AI feature | Where it is used | Purpose |
|-------------------|------------------|---------|
| MCP annotations | `@McpTool` / `@McpToolParam` on tool classes | Expose financial retrieval, market data, and math tools to MCP clients |
| Chroma `VectorStore` | FinQA and synthetic filing loaders/retrievers | Store and retrieve financial context with metadata filters |
| Ollama model starter | `spring-ai-starter-model-ollama` | Local chat plus embedding model integration |
| OpenAI model starter | `spring-ai-starter-model-openai` | OpenAI-compatible hosted chat providers, including Wafer Pass |
| Spring AI `Document` | FinQA and synthetic filing ingestion | Normalize filing text and citation metadata for vector search |
| Spring AI `ChatMemory` | Agent session message memory | Store user/assistant conversation turns by `sessionId` |

The application still keeps a custom `AgentSession` because financial research
requires auditable state beyond chat messages: evidence, extracted values,
tool-call records, deterministic calculation traces, metrics, and evaluator
results.

---

## End-User UI

After the server is running, open:

```text
http://localhost:8080/
```

The page provides one non-technical prompt box. The browser calls a unified
assistant endpoint that routes each request to the right workflow:

- simple metric prompts use LLM interpretation, then deterministic calculation
- prompt-supplied profitability trends go to the research memo workflow
- supported synthetic company prompts and follow-ups go to the multi-turn agent
- configured real-company fundamentals and valuation prompts go to the same
  capability-based agent workflow

Example calculation prompt:

```text
Calculate operating margin with operating income 12,345 and net sales 45,678.
```

The UI calls:

```http
POST /api/assistant/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "prompt": "Calculate current ratio with current assets 300 and current liabilities 150"
}
```

The response includes a `workflow` discriminator (`calculation`, `research`, or
`agent`), a top-level answer/status, and the structured workflow-specific
payload. This is the only user-facing chat endpoint.

Prompt-supplied research uses the same endpoint:

```http
POST /api/assistant/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "prompt": "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020."
}
```

Agent analysis also uses the same endpoint:

```http
POST /api/assistant/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "prompt": "Analyze Acme Cloud Systems profitability from 2021 to 2023."
}
```

Follow-up requests reuse the same persisted session id:

```http
POST /api/assistant/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "prompt": "Compare that with BetaRetail Holdings."
}
```

The same session can carry company context into a valuation workflow:

```http
POST /api/assistant/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "prompt": "Compare P/E ratio."
}
```

The agent response includes the final answer, plan steps, retrieved synthetic
filing evidence, extracted values, deterministic tool calls, calculation trace,
evaluator status, and next actions. Session snapshots are persisted locally
under `data/agent-sessions` by default.

Real-company fundamentals use the same response shape. When `FMP_API_KEY` is
configured, prompts such as the following can retrieve annual income statements,
extract revenue and operating income, call the Java math tools, and return a
traceable profitability trend:

```http
POST /api/assistant/chat
Content-Type: application/json

{
  "sessionId": "real-demo-001",
  "prompt": "Analyze Apple profitability from 2021 to 2023."
}
```

If the key is blank, the app still starts and returns a `needs_configuration`
provider result for real fundamentals. Audi-like companies are not silently
mapped to quote tickers; without an official-publication source or configured
fundamentals symbol, the agent returns an unavailable result.

For persistent local development, put your key in the ignored local profile at
the project root. Keeping it outside `src/main/resources` prevents the key from
being packaged into the application JAR.

```yaml
# application-local.yml
fundamentals:
  fmp:
    api-key: your-fmp-key
```

Run with:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

Supported prompt calculations:

- Operating margin
- Debt-to-equity ratio
- Current ratio
- Quick ratio
- Return on equity / ROE
- Percentage change
- Earnings per share / EPS
- P/E ratio
- EBITDA margin

---

## Supported Actions

The application intentionally exposes a small action set through the browser UI,
the single assistant chat endpoint, and MCP tools:

- Calculate supported financial ratios from prompt-supplied numbers.
- Generate profitability research memos when the prompt includes the needed
  period values.
- Run multi-turn synthetic-company profitability analysis over checked-in
  filings.
- Run configured real-company profitability analysis from annual fundamentals
  when `FMP_API_KEY` is available.
- Run configured real-company valuation comparison for P/E ratio by combining
  latest market quote data with EPS from annual fundamentals.
- Retrieve normalized annual income statement rows through the fundamentals
  REST endpoint or MCP tool.
- Retrieve latest available market quote data through the MCP market data tool.

Unsupported prompts should return a clear `unsupported`, `needs_input`, or
`needs_configuration` status instead of expanding into open-ended assistant
behavior.

---

## Architecture

See `docs/architecture.md` for the full application architecture, including
REST, MCP, RAG, and Research Copilot data flows.

```
LLM Client (Claude / GPT / Cursor / any MCP client)
        │
        │ Streamable HTTP  http://localhost:8080/mcp
        ▼
┌────────────────────────────────────────────────────┐
│               Spring Boot MCP Server              │
│                                                   │
│  @McpTool  retrieve-finqa-context   ───────► Chroma (VectorStore)
│  @McpTool  calculate-operating-margin             │
│  @McpTool  calculate-debt-to-equity               │
│  @McpTool  calculate-current-ratio                │
│  @McpTool  calculate-quick-ratio                  │
│  @McpTool  calculate-roe                          │
│  @McpTool  calculate-percentage-change            │
│  @McpTool  calculate-eps                          │
│  @McpTool  calculate-pe-ratio                     │
│  @McpTool  calculate-ebitda-margin                │
│  /api/assistant/chat ─► Unified assistant workflow │
│  /api/analyze/*  ───────► Demo REST endpoints     │
│  /actuator/metrics ─────► Micrometer observability│
└────────────────────────────────────────────────────┘
                ▲                            │
                │ embeddings                │ similarity search
                │                            ▼
                  Ollama                nomic-embed-text (local)
```

---

## RAG Flow

```mermaid
flowchart TD
    A["FinQA Dataset<br/>data/finqa/train.json"] --> B["FinQADatasetLoader"]
    B --> C["Create Spring AI Documents<br/>pre_text + table + post_text"]
    C --> D["Ollama Embedding Model<br/>nomic-embed-text"]
    D --> E["Chroma Vector Database"]

    U["User asks a financial question"] --> L["LLM / MCP Client"]
    L --> R["MCP Tool<br/>retrieve-finqa-context"]
    R --> E
    E --> R
    R --> L

    L --> X["LLM extracts numbers<br/>from retrieved filing text"]
    X --> M["MCP Math Tool<br/>example: calculate-operating-margin"]
    M --> J["Deterministic Java calculation"]
    J --> L
    L --> O["Final answer to user"]
```

In this project, RAG is implemented as the retrieval layer: FinQA documents are
embedded and stored in Chroma, then retrieved through the `retrieve-finqa-context`
MCP tool. The external LLM/MCP client performs orchestration and explanation,
while the LLM interprets calculation prompts and Java tools perform the
financial math deterministically.

---

## Project Layout

```
.
├── docker-compose.yml              # ChromaDB container
├── pom.xml                         # Maven deps: Spring Boot 4.0 + Spring AI 2.0.0
├── data/finqa/                     # Place FinQA train.json here (gitignored)
└── src/main/
    ├── java/com/example/finqa/
    │   ├── QuantRagMcpApplication.java
    │   ├── loader/
    │   │   ├── FinQAEntry.java                # FinQA JSON schema POJO
    │   │   └── FinQADatasetLoader.java        # On startup: parse JSON → embed → Chroma
    │   └── tools/
    │       ├── FinQARagTool.java              # @McpTool: similarity search over FinQA
    │       └── FinancialMathTools.java        # @McpTool: deterministic arithmetic
    └── resources/
        └── application.yml                    # MCP, Chroma, Ollama, ingestion config
```

---

## Prerequisites

- **Java 21** or higher
- **Maven 3.9+**
- **Docker** (for ChromaDB)
- **Ollama** (local LLM + embeddings)

---

## Running The Application

Use this path for local development: run Chroma in Docker, run Ollama on the
host, and run the Spring Boot app from Maven.

### 1. Start Chroma Only

```bash
docker compose up -d chroma
```

Chroma will be available at:

```text
http://localhost:8000
```

### 2. Start Ollama And Pull Models

Install [Ollama](https://ollama.com/download), then pull the chat and embedding
models:

```bash
ollama pull qwen2.5:7b
ollama pull nomic-embed-text
```

Ollama listens on `http://localhost:11434` by default. The app can auto-pull
missing models on startup, but pre-pulling avoids a slow first run.

### 3. Decide Whether To Load FinQA

The synthetic filing dataset is already checked in at:

```text
data/synthetic-filings/filings.json
```

It is loaded into Chroma by default and powers the agent workflow demo.

The full FinQA dataset is optional. To enable FinQA RAG retrieval, download the
FinQA train split and place it at:

```text
data/finqa/train.json
```

The FinQA file should be a JSON array of records with `pre_text`, `post_text`,
`table`, `qa`, and `id`. See
`src/main/java/com/example/finqa/loader/FinQAEntry.java` for the exact schema.
If the file is missing, FinQA ingestion is skipped and the synthetic workflow
still runs.

### 4. Run The Spring Boot Server

```bash
mvn spring-boot:run
```

The server starts on:

```text
http://localhost:8080
```

On startup the app will:

1. Connect to Chroma at `http://localhost:8000`.
2. Use Ollama embeddings from `http://localhost:11434`.
3. Index checked-in synthetic filings into the `finqa` Chroma collection.
4. Index `data/finqa/train.json` too, when the optional FinQA file exists.
5. Expose the UI, REST endpoints, MCP endpoint, and Actuator metrics.

### 5. Open The UI

```text
http://localhost:8080/
```

Use the same prompt box for calculations, research memos, and the synthetic
multi-turn workflow:

```text
Analyze Acme Cloud Systems profitability from 2021 to 2023.
Compare that with Google.
Which company improved operating margin the most?
```

Useful local URLs:

| Surface | URL |
|---------|-----|
| UI | `http://localhost:8080/` |
| REST unified assistant chat | `POST http://localhost:8080/api/assistant/chat` |
| REST fundamentals lookup | `GET http://localhost:8080/api/fundamentals/statements` |
| MCP Streamable HTTP | `http://localhost:8080/mcp` |
| Health | `http://localhost:8080/actuator/health` |

### Run Without Ingestion

For a faster startup that skips vector ingestion:

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--synthetic-filings.ingest.enabled=false --finqa.ingest.enabled=false"
```

The deterministic math endpoints and unified prompt UI still work. The agent
workflow can still use repository-backed synthetic filing retrieval when the
vector store is unavailable or empty.

---

## External Market Data

The MCP server includes `get-market-quote`, a Spring AI MCP tool that retrieves
the latest available quote for a ticker symbol from an external market data
provider.

Example MCP tool input:

```json
{
  "symbol": "AAPL"
}
```

Example response shape:

```json
{
  "symbol": "AAPL",
  "price": 231.59,
  "currency": "USD",
  "source": "Yahoo Finance",
  "asOf": "2026-08-28T22:00:09",
  "freshness": "latest available; may be delayed",
  "status": "ok",
  "message": "Quote retrieved from Yahoo Finance chart endpoint."
}
```

The default implementation uses Yahoo Finance's no-key chart endpoint. This is
useful for demos and external-source integration, but it should be treated as
latest-available or delayed market data. For production-grade real-time quotes,
replace the `MarketDataProvider` implementation with a licensed provider such
as Polygon, IEX Cloud, Alpha Vantage, Financial Modeling Prep, or a brokerage
API and keep the same `get-market-quote` tool contract.

---


For quick testing without an MCP client, the app exposes demo endpoints that
invoke the same deterministic math tools directly:

```bash
# Operating margin
curl "http://localhost:8080/api/analyze/operating-margin?operatingIncome=12345&netSales=45678"

# Debt-to-equity
curl "http://localhost:8080/api/analyze/debt-to-equity?totalLiabilities=200&totalShareholderEquity=100"

# Quick ratio
curl "http://localhost:8080/api/analyze/quick-ratio?currentAssets=300&inventory=50&currentLiabilities=150"

# Current ratio
curl "http://localhost:8080/api/analyze/current-ratio?currentAssets=300&currentLiabilities=150"

```

Each returns a JSON trace showing the extracted numbers, the tool called, the
raw result, and a human-readable answer — demonstrating the full
Program-of-Thought flow.

---

## Docker

The default `docker compose` file runs the app container plus Chroma. It expects
Ollama to be running on the host machine.

```bash
# Build the JAR first
mvn clean package -DskipTests

# Start everything
docker compose up -d
```

Container URLs:

| Service | URL |
|---------|-----|
| App | `http://localhost:8080` |
| Chroma | `http://localhost:8000` |
| Ollama from app container | `http://host.docker.internal:11434` |

The compose file sets `FINQA_INGEST=false` for faster container startup because
the full FinQA dataset is optional and can be large. Synthetic filing ingestion
remains enabled unless you add `SYNTHETIC_FILINGS_INGEST=false` to the app
service environment.

To tail logs:

```bash
docker compose logs -f app
```

To stop the stack:

```bash
docker compose down
```

---

## Example Orchestration Workflow

This is what a typical MCP-driven client conversation looks like:

1. **User:** "What's the operating margin for company X in 2019?"
2. **LLM** calls `retrieve-finqa-context(query="operating income 2019")`.
3. **RAG tool** returns the matching FinQA filing chunk (pre-text + table + post-text).
4. **LLM** reads the chunk and extracts `Operating Income = 12,345` and `Net Sales = 45,678`.
5. **LLM** calls `calculate-operating-margin(operatingIncome=12345, netSales=45678)`.
6. **Math tool** returns `27.0748` deterministically.
7. **LLM** reports: "The operating margin is approximately 27.07%."

Step 6 is the Program-of-Thought guarantee: the LLM never does the arithmetic.

## Agent Workflows

The direct research workflow is documented in
`docs/research-copilot-workflow.md`. The multi-turn agent uses a capability
registry and an LLM-backed planner:

1. The LLM planner reads the prompt plus session context and returns structured
   JSON: workflow, companies, years, metric, comparison flag, and whether prior
   companies should be reused.
2. Java validates the plan against `AgentCapabilityRegistry`.
3. Java resolves companies and executes only approved tools.
4. Financial formulas run through deterministic `FinancialMathTools`.
5. The evaluator checks evidence, extracted values, tool traces, and warnings.

Current agent capabilities:

| Workflow | Metric | Data/tools |
|----------|--------|------------|
| `profitability_trend_analysis` | `operating_margin` | annual fundamentals or synthetic filings, operating income, revenue/net sales, percentage change |
| `valuation_comparison` | `pe_ratio` | latest market quote plus EPS from annual fundamentals |


---

## Using Wafer Pass Hosted Inference

The default profile uses Ollama for both chat and embeddings. The `prod`
profile switches only chat inference to Wafer Pass through Spring AI's
OpenAI-compatible client. Embeddings stay on Ollama so existing Chroma vectors
remain compatible with local ingestion.

```bash
SPRING_PROFILES_ACTIVE=prod
WAFER_API_KEY=...
WAFER_CHAT_MODEL=...
WAFER_BASE_URL=https://pass.wafer.ai/v1
OLLAMA_URL=http://localhost:11434
OLLAMA_EMBED_MODEL=nomic-embed-text
```

On Windows PowerShell:

```powershell
$env:SPRING_PROFILES_ACTIVE = "prod"
$env:WAFER_API_KEY = "..."
$env:WAFER_CHAT_MODEL = "..."
$env:WAFER_BASE_URL = "https://pass.wafer.ai/v1"
$env:OLLAMA_URL = "http://localhost:11434"
$env:OLLAMA_EMBED_MODEL = "nomic-embed-text"
mvn spring-boot:run
```

For deployed JARs:

```bash
java -jar target/quant-rag-mcp-0.0.1-SNAPSHOT.jar
```

This deployment profile still needs Chroma running and reachable through `CHROMA_HOST` /
`CHROMA_PORT`. It also needs Ollama reachable for embeddings unless the Chroma
collection has already been built and no endpoint triggers new embedding calls.

### Test Wafer Pass Locally

Use the `wafer` profile when you want local Chroma and local Ollama embeddings,
but Wafer Pass for chat inference:

```bash
docker compose up -d chroma
ollama pull nomic-embed-text

SPRING_PROFILES_ACTIVE=wafer
WAFER_API_KEY=...
WAFER_CHAT_MODEL=...
WAFER_BASE_URL=https://pass.wafer.ai/v1
OLLAMA_URL=http://localhost:11434
mvn spring-boot:run
```

On Windows PowerShell:

```powershell
docker compose up -d chroma
ollama pull nomic-embed-text

$env:SPRING_PROFILES_ACTIVE = "wafer"
$env:WAFER_API_KEY = "..."
$env:WAFER_CHAT_MODEL = "..."
$env:WAFER_BASE_URL = "https://pass.wafer.ai/v1"
$env:OLLAMA_URL = "http://localhost:11434"
mvn spring-boot:run
```

You can also pass the profile directly to Maven. Keep
`-Dspring-boot.run.profiles=wafer` outside `spring-boot.run.arguments`:

```powershell
mvn spring-boot:run `
  "-Dspring-boot.run.profiles=wafer" `
  "-Dspring-boot.run.arguments=--synthetic-filings.ingest.enabled=true --finqa.ingest.enabled=false"
```

Then test the Wafer-backed LLM routing through the unified assistant endpoint:

```bash
curl -X POST http://localhost:8080/api/assistant/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"wafer-local-test","prompt":"Calculate current ratio with current assets 300 and current liabilities 150"}'
```

---

## License

MIT — see source headers. The FinQA dataset itself is governed by its own
license; please consult the [FinQA paper](https://arxiv.org/abs/2109.00122) and
the dataset's release terms before redistributing.

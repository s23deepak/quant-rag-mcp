# QuantRAG MCP

A **Program-of-Thought** (PoT) financial reasoning orchestrator exposed as an
**MCP server** over **Streamable HTTP**. The LLM orchestrates between:

1. **RAG retrieval** — semantic search over the [FinQA](https://huggingface.co/datasets/fin-q-a/finqa) dataset stored in Chroma.
2. **Number extraction** — the LLM reads the retrieved filing text and pulls out the numbers.
3. **Deterministic math** — plain Java methods do the arithmetic so the LLM never hallucinates arithmetic.

Built with **Spring Boot 4.0 + Spring AI 2.0.0 + Chroma + Ollama + MCP WebMVC**. Runs fully local — no API key required.

---

## Spring AI Features Used

This project intentionally uses Spring AI as the integration layer for the
agentic workflow:

| Spring AI feature | Where it is used | Purpose |
|-------------------|------------------|---------|
| MCP annotations | `@McpTool` / `@McpToolParam` on tool classes | Expose financial retrieval, market data, and math tools to MCP clients |
| Chroma `VectorStore` | FinQA and synthetic filing loaders/retrievers | Store and retrieve financial context with metadata filters |
| Ollama model starter | `spring-ai-starter-model-ollama` | Local chat and embedding model integration |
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

- simple metric prompts go to deterministic calculation
- prompt-supplied profitability trends go to the research memo workflow
- supported synthetic company prompts and follow-ups go to the multi-turn agent
- configured real-company fundamentals prompts go to the same agent workflow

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
payload. Existing direct endpoints remain available for API clients.

Direct calculation endpoint:

```http
POST /api/chat
Content-Type: application/json

{
  "prompt": "Calculate current ratio with current assets 300 and current liabilities 150"
}
```

Direct research endpoint:

```http
POST /api/research
Content-Type: application/json

{
  "prompt": "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020."
}
```

The research response includes an analyst memo, metric table, prompt evidence,
deterministic calculation trace, evaluator status, caveats, and next actions.

Direct agent endpoint:

```http
POST /api/agent/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "message": "Analyze Acme Cloud Systems profitability from 2021 to 2023."
}
```

Follow-up requests reuse the same persisted session id:

```http
POST /api/agent/chat
Content-Type: application/json

{
  "sessionId": "demo-001",
  "message": "Compare that with BetaRetail Holdings."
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

## GraphQL API

GraphQL is available at:

```text
http://localhost:8080/graphql
```

GraphiQL is enabled for local exploration at:

```text
http://localhost:8080/graphiql
```

Example query:

```graphql
query {
  analyzePrompt(prompt: "Calculate operating margin with operating income 25 and net sales 100") {
    status
    metric
    tool
    result
    answer
    extractedNumbers {
      key
      value
    }
    missingInputs
  }
}
```

Research workflow query:

```graphql
query {
  researchCopilot(prompt: "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020.") {
    status
    intent
    memo
    metrics {
      metric
      period
      result
      tool
    }
    evaluation {
      status
      checksPassed
      warnings
    }
  }
}
```

GraphQL uses the same prompt analysis service as the REST chat endpoint and UI.
The research query uses the Research Copilot workflow service.

Agent workflow query:

```graphql
query {
  agentChat(
    sessionId: "graphql-demo"
    message: "Analyze Acme Cloud Systems profitability from 2021 to 2023."
  ) {
    status
    answer
    intent
    plan {
      id
      type
      status
    }
    evidence {
      docId
      ticker
      fiscalYear
    }
    metrics {
      company
      ticker
      metric
      period
      result
      tool
    }
    toolCalls {
      tool
      status
    }
    evaluation {
      status
      warnings
    }
  }
}
```

Real fundamentals query:

```graphql
query {
  financialStatements(symbol: "AAPL", company: "Apple Inc.", startYear: 2021, endYear: 2023) {
    provider
    status
    rows {
      fiscalYear
      revenue
      operatingIncome
      reportedCurrency
      sourceLabel
    }
  }
}
```

---

## Architecture

See `docs/architecture.md` for the full application architecture, including
REST, GraphQL, MCP, RAG, and Research Copilot data flows.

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
│  /api/research ─────► Research Copilot workflow   │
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
while Java tools perform the financial math deterministically.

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
5. Expose the UI, REST endpoints, GraphQL endpoint, MCP endpoint, and Actuator metrics.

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
| REST agent chat | `POST http://localhost:8080/api/agent/chat` |
| GraphQL | `http://localhost:8080/graphql` |
| GraphiQL | `http://localhost:8080/graphiql` |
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

## Testing with MCP Inspector

Once the server is up on port 8080, point the MCP Inspector at the Streamable
HTTP endpoint:

```bash
npx @modelcontextprotocol/inspector http://localhost:8080/mcp
```

You should see these tools registered:
- `retrieve-finqa-context`
- `retrieve-synthetic-filing-context`
- `extract-financial-values`
- `get-market-quote`
- `search-company-symbols`
- `get-financial-statements`
- `calculate-operating-margin`
- `calculate-debt-to-equity`
- `calculate-current-ratio`
- `calculate-quick-ratio`
- `calculate-roe`
- `calculate-percentage-change`
- `calculate-eps`
- `calculate-pe-ratio`
- `calculate-ebitda-margin`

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

## Demo REST Endpoints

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

# Return on equity
curl "http://localhost:8080/api/analyze/roe?netIncome=50&shareholderEquity=200"

# Percentage change
curl "http://localhost:8080/api/analyze/percentage-change?oldValue=100&newValue=125"

# Earnings per share
curl "http://localhost:8080/api/analyze/eps?netIncome=1000000&weightedAverageShares=100000"

# P/E ratio
curl "http://localhost:8080/api/analyze/pe-ratio?marketPricePerShare=150&earningsPerShare=5"

# EBITDA margin
curl "http://localhost:8080/api/analyze/ebitda-margin?ebitda=50000&netSales=200000"
```

Each returns a JSON trace showing the extracted numbers, the tool called, the
raw result, and a human-readable answer — demonstrating the full
Program-of-Thought flow.

---

## Observability

Micrometer metrics are exposed via Spring Boot Actuator:

```bash
# Health check
curl http://localhost:8080/actuator/health

# Custom MCP tool metrics
curl http://localhost:8080/actuator/metrics/mcp.tool.calls
curl http://localhost:8080/actuator/metrics/mcp.tool.duration

# Market quote tool count by tool tag
curl "http://localhost:8080/actuator/metrics/mcp.tool.calls?tag=tool:get-market-quote"

# FinQA ingestion counter (populated after dataset load)
curl http://localhost:8080/actuator/metrics/finqa.ingested.documents

# Synthetic filing ingestion counter
curl http://localhost:8080/actuator/metrics/synthetic.filings.ingested.documents
```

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

## Research Copilot Workflow

The first agentic workflow is documented in
`docs/research-copilot-workflow.md`. It supports profitability trend analysis
with operating margin, EBITDA margin, return on equity, EPS, and percentage
change. The implementation keeps the first slice deterministic:

1. Classify the prompt as profitability trend analysis.
2. Select the supported profitability metric.
3. Extract periods and numeric inputs from the prompt.
4. Call deterministic Java math tools.
5. Build an analyst-style memo.
6. Run an evaluator pass for tool traces, evidence, and caveats.

This provides the agentic workflow shape while keeping calculations auditable.
Future slices can swap prompt evidence for FinQA retrieval, SEC filings, or
external financial data providers without changing the response contract.

The planned real-company fundamentals expansion is broken down in
`docs/real-company-fundamentals-stories.md`.

---

## Configuration

All configuration lives in `src/main/resources/application.yml`. Key properties:

| Property                         | Default                                  | Description                              |
|----------------------------------|------------------------------------------|------------------------------------------|
| `spring.ai.mcp.server.protocol`  | `STREAMABLE`                              | MCP transport protocol                   |
| `spring.ai.mcp.server.name`      | `quant-rag-mcp`                          | MCP server identifier                    |
| `spring.ai.ollama.base-url`      | `${OLLAMA_URL}` (`http://localhost:11434`) | Ollama server URL                       |
| `spring.ai.ollama.chat.options.model`     | `${OLLAMA_CHAT_MODEL}` (`qwen2.5:7b`) | Chat model for tool orchestration |
| `spring.ai.ollama.embedding.options.model` | `${OLLAMA_EMBED_MODEL}` (`nomic-embed-text`) | Embedding model for RAG ingestion |
| `spring.ai.ollama.init.pull-model-strategy` | `when_missing`                  | Auto-pull missing models on startup     |
| `spring.ai.vectorstore.chroma.collection-name` | `finqa`             | Chroma collection name                   |
| `spring.ai.vectorstore.chroma.initialize-schema` | `true`              | Auto-create the collection on startup    |
| `finqa.dataset.path`             | `${user.dir}/data/finqa/train.json`       | Path to FinQA train.json                 |
| `finqa.ingest.enabled`           | `true`                                   | Toggle ingestion on startup             |
| `finqa.ingest.batch-size`        | `200`                                    | Docs per Chroma add() call               |
| `finqa.ingest.max-records`       | `-1` (all)                               | Truncate to N records (helpful for dev)  |
| `synthetic-filings.ingest.enabled` | `true`                                 | Toggle synthetic filing Chroma ingestion |
| `synthetic-filings.ingest.batch-size` | `100`                              | Synthetic docs per Chroma add() call     |
| `market-data.yahoo.base-url`     | `https://query1.finance.yahoo.com`      | External quote provider base URL         |
| `fundamentals.provider`          | `fmp`                                    | Real fundamentals provider selector      |
| `fundamentals.fmp.base-url`      | `https://financialmodelingprep.com/stable` | FMP REST API base URL                 |
| `fundamentals.fmp.api-key`       | `${FMP_API_KEY:}`                         | FMP key; blank keeps provider disabled   |
| `fundamentals.timeout-ms`        | `5000`                                   | Fundamentals provider timeout            |
| `fundamentals.aliases.apple`     | `AAPL`                                   | Deterministic name-to-symbol alias       |
| `fundamentals.aliases.google`    | `GOOG`                                   | Deterministic name-to-symbol alias       |
| `fundamentals.aliases.microsoft` | `MSFT`                                   | Deterministic name-to-symbol alias       |
| `fundamentals.aliases.samsung`   | `005930.KS`                              | Deterministic name-to-symbol alias       |

---

## Using OpenAI Instead of Ollama

To use a hosted model provider instead:

1. Swap the dependency in `pom.xml`:
   ```xml
   <!-- Remove -->
   <dependency>
       <groupId>org.springframework.ai</groupId>
       <artifactId>spring-ai-starter-model-ollama</artifactId>
   </dependency>
   <!-- Add -->
   <dependency>
       <groupId>org.springframework.ai</groupId>
       <artifactId>spring-ai-starter-model-openai</artifactId>
   </dependency>
   ```
2. Update `application.yml`:
   ```yaml
   spring:
     ai:
       openai:
         api-key: ${OPENAI_API_KEY}
         chat:
           options:
             model: gpt-4o-mini
         embedding:
           options:
             model: text-embedding-3-small
   ```
3. Set the key: `export OPENAI_API_KEY=sk-...`

---

## Useful Commands

| Task                     | Command                              |
|--------------------------|--------------------------------------|
| Run the server           | `mvn spring-boot:run`                |
| Run without ingestion    | `mvn spring-boot:run -Dspring-boot.run.arguments="--synthetic-filings.ingest.enabled=false --finqa.ingest.enabled=false"` |
| Run tests                | `mvn test`                           |
| Package the jar          | `mvn clean package`                  |
| Start Chroma only        | `docker compose up -d chroma`        |
| Start app + Chroma       | `docker compose up -d`               |
| Stop Chroma              | `docker compose down`                |
| Wipe Chroma data         | `docker compose down -v`             |
| Pull Ollama chat model   | `ollama pull qwen2.5:7b`             |
| Pull Ollama embed model  | `ollama pull nomic-embed-text`       |
| Launch MCP Inspector     | `npx @modelcontextprotocol/inspector http://localhost:8080/mcp` |

---

## License

MIT — see source headers. The FinQA dataset itself is governed by its own
license; please consult the [FinQA paper](https://arxiv.org/abs/2109.00122) and
the dataset's release terms before redistributing.

# QuantRAG MCP

A **Program-of-Thought** (PoT) financial reasoning orchestrator exposed as an
**MCP server** over **Streamable HTTP**. The LLM orchestrates between:

1. **RAG retrieval** — semantic search over the [FinQA](https://huggingface.co/datasets/fin-q-a/finqa) dataset stored in Chroma.
2. **Number extraction** — the LLM reads the retrieved filing text and pulls out the numbers.
3. **Deterministic math** — plain Java methods do the arithmetic so the LLM never hallucinates arithmetic.

Built with **Spring Boot 4.0 + Spring AI 2.0.0 + Chroma + Ollama + MCP WebMVC**. Runs fully local — no API key required.

---

## Architecture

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

## Getting Started

### 1. Start ChromaDB

```bash
docker compose up -d
```

Chroma will be available at `http://localhost:8000`.

### 2. Download the FinQA dataset

Download the FinQA train split (e.g. from HuggingFace) and place it at:

```
data/finqa/train.json
```

The file should be a JSON array of records. Each record has:
- `pre_text`: array of strings (text before the table)
- `post_text`: array of strings (text after the table)
- `table`: 2D array of strings (financial table)
- `qa`: `{ question, program, gold }` — the natural-language question and gold answer
- `id`: unique identifier

See `src/main/java/com/example/finqa/loader/FinQAEntry.java` for the exact schema.

### 3. Install Ollama and pull the models

Install [Ollama](https://ollama.com/download), then pull the chat model and the
embedding model used by the RAG ingestion:

```bash
ollama pull qwen2.5:7b
ollama pull nomic-embed-text
```

Ollama listens on `http://localhost:11434` by default. The application is
configured to auto-pull missing models at startup
(`spring.ai.ollama.init.pull-model-strategy=when_missing`), so this step is
optional — but pre-pulling avoids a slow first startup.

### 4. Run the server

```bash
mvn spring-boot:run
```

On startup the `FinQADatasetLoader` will:
1. Read `data/finqa/train.json`
2. Build one `Document` per record (pre-text + table + post-text)
3. Embed each document locally with `nomic-embed-text` via Ollama
4. Add it to the `finqa` Chroma collection

---

## Testing with MCP Inspector

Once the server is up on port 8080, point the MCP Inspector at the Streamable
HTTP endpoint:

```bash
npx @modelcontextprotocol/inspector http://localhost:8080/mcp
```

You should see these tools registered:
- `retrieve-finqa-context`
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

# FinQA ingestion counter (populated after dataset load)
curl http://localhost:8080/actuator/metrics/finqa.ingested.documents
```

---

## Docker

Build and run the entire stack (app + Chroma) with one command:

```bash
# Build the JAR first
mvn clean package -DskipTests

# Start everything
docker compose up -d
```

The app container connects to Chroma internally and to Ollama on your host
machine (`host.docker.internal:11434`).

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
| Run tests                | `mvn test`                           |
| Package the jar          | `mvn clean package`                  |
| Start Chroma             | `docker compose up -d`               |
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

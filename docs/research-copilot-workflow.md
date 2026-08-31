# Research Copilot Workflow

## Purpose

The Research Copilot is an agentic finance workflow for analyst-style research
answers. It coordinates retrieval, metric selection, deterministic financial
math, evidence tracking, and an evaluator pass before returning a final memo.

The first production slice supports profitability trend analysis. It is scoped
to questions that compare profitability over time using prompt-supplied numbers
or retrieved financial context.

## First Supported Use Case

Profitability trend analysis answers questions such as:

```text
Analyze whether profitability improved from 2018 to 2020 using operating margin
with operating income 80 and net sales 400 in 2018, and operating income 120 and
net sales 500 in 2020.
```

The first metrics are:

- Operating margin
- EBITDA margin
- Return on equity
- Earnings per share
- Percentage change

## Agent Flow

1. Interpret the user prompt and classify the research intent.
2. Select supported metrics that match the prompt.
3. Retrieve or identify evidence snippets that contain the relevant context.
4. Extract required numeric inputs for each metric and period.
5. Call deterministic Java math tools for every calculation.
6. Assemble a concise analyst memo with findings, metrics, evidence, and caveats.
7. Run an evaluator pass that checks traceability, missing data, tool usage, and unsupported recommendation language.
8. Return a structured response for REST, GraphQL, UI, and MCP clients.

## Response Contract

The response includes:

- `status`: `complete`, `partial`, `needs_input`, or `unsupported`
- `intent`: detected research intent
- `memo`: analyst-style prose
- `metrics`: calculated metrics and period-specific values
- `evidence`: snippets used to support the answer
- `evaluation`: evaluator pass/fail status and warnings
- `calculationTrace`: deterministic tool calls and formulas
- `nextActions`: suggested follow-up work

## Guardrails

- The LLM does not perform arithmetic in the final workflow. Calculations must be routed through Java tools.
- The memo must identify missing data instead of filling gaps.
- Investment recommendations are out of scope for this slice.
- Every calculated figure must include a tool name and input values.
- Evidence snippets should be traceable to prompt text, FinQA context, or future external data providers.

## Future Integrations

The workflow can later add:

- Financial Datasets for live company fundamentals.
- SEC filing ingestion for issuer-specific RAG.
- Consensus or SciSpace for research-methodology support.
- Alpaca or IBKR for read-only portfolio context.

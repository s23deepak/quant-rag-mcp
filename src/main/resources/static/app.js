const form = document.querySelector("#prompt-form");
const promptInput = document.querySelector("#prompt");
const conversation = document.querySelector("#conversation");
const statusPill = document.querySelector("#status-pill");

const storedSessionId = localStorage.getItem("quantRagAgentSessionId") || `demo-${Date.now()}`;
localStorage.setItem("quantRagAgentSessionId", storedSessionId);

form.addEventListener("submit", async (event) => {
    event.preventDefault();
    const prompt = promptInput.value.trim();
    if (!prompt) {
        promptInput.focus();
        return;
    }

    appendMessage("user", prompt);
    promptInput.value = "";
    setBusy(true);

    try {
        const response = await fetch("/api/assistant/chat", {
            method: "POST",
            headers: {
                "Content-Type": "application/json"
            },
            body: JSON.stringify({ sessionId: storedSessionId, prompt })
        });

        if (!response.ok) {
            throw new Error(`Request failed with status ${response.status}`);
        }

        const assistantResponse = await response.json();
        if (assistantResponse.workflow === "research") {
            appendResearch(assistantResponse.research, assistantResponse);
        } else if (assistantResponse.workflow === "agent") {
            appendAgent(assistantResponse.agent, assistantResponse);
        } else {
            appendAnalysis(assistantResponse.analysis, assistantResponse);
        }
    } catch (error) {
        appendMessage("assistant needs-input", "I could not complete that request. Check that the server is running, then try again.");
    } finally {
        setBusy(false);
    }
});

function appendMessage(className, text) {
    const article = document.createElement("article");
    article.className = `message ${className}`;
    const paragraph = document.createElement("p");
    paragraph.textContent = text;
    article.appendChild(paragraph);
    conversation.appendChild(article);
    article.scrollIntoView({ block: "end", behavior: "smooth" });
}

function appendAnalysis(analysis, response) {
    const article = document.createElement("article");
    article.className = analysis.status === "complete" ? "message assistant" : "message assistant needs-input";

    const answer = document.createElement("p");
    answer.className = "answer";
    answer.textContent = analysis.answer;
    article.appendChild(answer);

    if (analysis.status === "complete") {
        const trace = document.createElement("div");
        trace.className = "trace";
        trace.appendChild(line("Route", formatRoute(response)));
        trace.appendChild(line("Metric", analysis.metric));
        trace.appendChild(line("Tool", analysis.tool));
        trace.appendChild(line("Numbers", formatNumbers(analysis.extractedNumbers)));
        trace.appendChild(line("Raw result", Number(analysis.result).toFixed(4)));
        article.appendChild(trace);
    } else if (analysis.missingInputs && analysis.missingInputs.length > 0) {
        const detail = document.createElement("p");
        detail.textContent = `Missing: ${analysis.missingInputs.join(", ")}`;
        article.appendChild(detail);
    }

    conversation.appendChild(article);
    article.scrollIntoView({ block: "end", behavior: "smooth" });
}

function appendResearch(research, response) {
    const article = document.createElement("article");
    article.className = research.status === "complete" ? "message assistant research" : "message assistant needs-input research";

    const memo = document.createElement("p");
    memo.className = "answer";
    memo.textContent = research.memo;
    article.appendChild(memo);

    if (research.metrics && research.metrics.length > 0) {
        const table = document.createElement("table");
        table.className = "metric-table";
        table.innerHTML = "<thead><tr><th>Metric</th><th>Period</th><th>Result</th><th>Tool</th></tr></thead>";
        const body = document.createElement("tbody");
        research.metrics.forEach((metric) => {
            const row = document.createElement("tr");
            row.appendChild(cell(metric.metric));
            row.appendChild(cell(metric.period));
            row.appendChild(cell(formatMetricResult(metric)));
            row.appendChild(cell(metric.tool));
            body.appendChild(row);
        });
        table.appendChild(body);
        article.appendChild(table);
    }

    const trace = document.createElement("div");
    trace.className = "trace";
    trace.appendChild(line("Route", formatRoute(response)));
    trace.appendChild(line("Intent", research.intent || "not detected"));
    trace.appendChild(line("Evaluator", `${research.evaluation.status}: ${research.evaluation.checksPassed.join(", ")}`));
    if (research.evaluation.warnings.length > 0) {
        trace.appendChild(line("Warnings", research.evaluation.warnings.join(" ")));
    }
    if (research.calculationTrace.length > 0) {
        trace.appendChild(line("Calculation trace", research.calculationTrace.map(({ tool, result }) => `${tool}=${Number(result).toFixed(4)}`).join(", ")));
    }
    article.appendChild(trace);

    if (research.nextActions && research.nextActions.length > 0) {
        const detail = document.createElement("p");
        detail.className = "next-actions";
        detail.textContent = `Next: ${research.nextActions.join(" ")}`;
        article.appendChild(detail);
    }

    conversation.appendChild(article);
    article.scrollIntoView({ block: "end", behavior: "smooth" });
}

function appendAgent(agent, response) {
    const article = document.createElement("article");
    article.className = agent.status === "complete" ? "message assistant research" : "message assistant needs-input research";

    const answer = document.createElement("p");
    answer.className = "answer";
    answer.textContent = agent.answer;
    article.appendChild(answer);

    if (agent.metrics && agent.metrics.length > 0) {
        const table = document.createElement("table");
        table.className = "metric-table";
        table.innerHTML = "<thead><tr><th>Company</th><th>Metric</th><th>Period</th><th>Result</th><th>Tool</th></tr></thead>";
        const body = document.createElement("tbody");
        agent.metrics.forEach((metric) => {
            const row = document.createElement("tr");
            row.appendChild(cell(metric.company || metric.ticker));
            row.appendChild(cell(metric.metric));
            row.appendChild(cell(metric.period));
            row.appendChild(cell(formatMetricResult(metric)));
            row.appendChild(cell(metric.tool));
            body.appendChild(row);
        });
        table.appendChild(body);
        article.appendChild(table);
    }

    const trace = document.createElement("div");
    trace.className = "trace";
    trace.appendChild(line("Route", formatRoute(response)));
    trace.appendChild(line("Session", agent.sessionId));
    trace.appendChild(line("Intent", agent.intent || "not detected"));
    trace.appendChild(line("Plan", summarizePlan(agent.plan || [])));
    trace.appendChild(line("Evidence", summarizeEvidence(agent.evidence || [])));
    trace.appendChild(line("Extracted values", `${(agent.extractedValues || []).length}`));
    trace.appendChild(line("Tools", summarizeTools(agent.toolCalls || [])));
    trace.appendChild(line("Evaluator", `${agent.evaluation.status}: ${agent.evaluation.checksPassed.join(", ")}`));
    if (agent.evaluation.warnings.length > 0) {
        trace.appendChild(line("Warnings", agent.evaluation.warnings.join(" ")));
    }
    article.appendChild(trace);

    if (agent.nextActions && agent.nextActions.length > 0) {
        const detail = document.createElement("p");
        detail.className = "next-actions";
        detail.textContent = `Next: ${agent.nextActions.join(" ")}`;
        article.appendChild(detail);
    }

    conversation.appendChild(article);
    article.scrollIntoView({ block: "end", behavior: "smooth" });
}

function line(label, value) {
    const item = document.createElement("div");
    item.append(`${label}: `);
    const code = document.createElement("code");
    code.textContent = value;
    item.appendChild(code);
    return item;
}

function formatNumbers(numbers) {
    return numbers
        .map(({ key, value }) => `${key}=${value}`)
        .join(", ");
}

function formatMetricResult(metric) {
    if (metric.unit === "%") {
        return `${Number(metric.result).toFixed(2)}%`;
    }
    if (metric.unit === "$") {
        return `$${Number(metric.result).toFixed(2)}`;
    }
    return Number(metric.result).toFixed(2);
}

function cell(value) {
    const tableCell = document.createElement("td");
    tableCell.textContent = value;
    return tableCell;
}

function summarizePlan(plan) {
    return plan.map(({ id, status }) => `${id}:${status}`).join(", ");
}

function summarizeEvidence(evidence) {
    return evidence.map(({ docId, provider, ticker, fiscalYear, currency }) => {
        if (provider && provider !== "synthetic-filings") {
            return `${provider}:${ticker || docId}:FY${fiscalYear}${currency ? `:${currency}` : ""}`;
        }
        return docId;
    }).join(", ");
}

function summarizeTools(toolCalls) {
    return toolCalls.map(({ tool, status }) => `${tool}:${status}`).join(", ");
}

function formatRoute(response) {
    if (!response || !response.routeSource) {
        return "unknown";
    }
    return response.routeReason ? `${response.routeSource}: ${response.routeReason}` : response.routeSource;
}

function setBusy(isBusy) {
    form.querySelector("button").disabled = isBusy;
    statusPill.textContent = isBusy ? "Thinking" : "Ready";
}

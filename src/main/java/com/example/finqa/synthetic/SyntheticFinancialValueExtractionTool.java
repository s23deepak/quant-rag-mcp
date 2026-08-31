package com.example.finqa.synthetic;

import java.util.ArrayList;
import java.util.List;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class SyntheticFinancialValueExtractionTool {

    private final MeterRegistry meterRegistry;

    public SyntheticFinancialValueExtractionTool(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @McpTool(
        name = "extract-financial-values",
        description = "Extracts requested financial fields from synthetic filing evidence into structured values."
    )
    public List<ExtractedFinancialValue> extractFinancialValues(
            @McpToolParam(description = "Retrieved synthetic filing evidence", required = true)
            List<SyntheticFilingEvidence> evidence,
            @McpToolParam(description = "Fields to extract, such as operatingIncome and netSales", required = true)
            List<String> fields) {

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            List<ExtractedFinancialValue> extracted = new ArrayList<>();
            for (SyntheticFilingEvidence item : evidence) {
                for (String field : fields) {
                    Double value = item.facts() == null ? null : item.facts().get(field);
                    extracted.add(new ExtractedFinancialValue(
                            field,
                            value,
                            item.company(),
                            item.ticker(),
                            item.fiscalYear(),
                            item.docId(),
                            value == null ? "missing" : "present",
                            item.snippet()));
                }
            }
            meterRegistry.counter("mcp.tool.calls", "tool", "extract-financial-values").increment();
            return extracted;
        } finally {
            sample.stop(meterRegistry.timer("mcp.tool.duration", "tool", "extract-financial-values"));
        }
    }
}

package com.example.finqa.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import com.example.finqa.external.FinancialStatementResult;
import com.example.finqa.external.FinancialStatementRow;
import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingEvidence;

import org.springframework.stereotype.Component;

@Component
public class FinancialStatementEvidenceAdapter {

    public List<SyntheticFilingEvidence> toEvidence(FinancialStatementResult result) {
        return result.rows().stream()
                .map(row -> new SyntheticFilingEvidence(
                        docId(row),
                        company(row, result),
                        row.symbol(),
                        row.fiscalYear(),
                        "annual_income_statement",
                        snippet(row),
                        row.presentFields(),
                        "external-fundamentals",
                        row.provider(),
                        row.reportedCurrency(),
                        row.sourceLabel()))
                .toList();
    }

    public List<ExtractedFinancialValue> toExtractedValues(
            List<SyntheticFilingEvidence> evidence,
            List<String> fields) {
        List<ExtractedFinancialValue> values = new ArrayList<>();
        for (SyntheticFilingEvidence item : evidence) {
            for (String field : fields) {
                Double value = item.facts() == null ? null : item.facts().get(field);
                values.add(new ExtractedFinancialValue(
                        field,
                        value,
                        item.company(),
                        item.ticker(),
                        item.fiscalYear(),
                        item.docId(),
                        value == null ? "missing" : "present",
                        item.snippet(),
                        item.sourceType(),
                        item.provider(),
                        item.currency()));
            }
        }
        return values;
    }

    private static String docId(FinancialStatementRow row) {
        return (row.provider() + "-" + row.symbol() + "-" + row.fiscalYear() + "-income-statement")
                .toLowerCase(Locale.ROOT);
    }

    private static String company(FinancialStatementRow row, FinancialStatementResult result) {
        if (row.company() != null && !row.company().isBlank()) {
            return row.company();
        }
        if (result.company() != null && !result.company().isBlank()) {
            return result.company();
        }
        return row.symbol();
    }

    private static String snippet(FinancialStatementRow row) {
        String fields = row.presentFields().entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        return row.provider() + " income statement " + row.symbol()
                + " FY" + row.fiscalYear() + ": " + fields;
    }
}

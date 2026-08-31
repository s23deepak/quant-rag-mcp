package com.example.finqa.synthetic;

import java.util.List;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SyntheticFinancialValueExtractionToolTest {

    private final SyntheticFilingRepository repository = new SyntheticFilingRepository(
            new com.fasterxml.jackson.databind.ObjectMapper());
    private final SyntheticFinancialValueExtractionTool tool =
            new SyntheticFinancialValueExtractionTool(new SimpleMeterRegistry());

    @Test
    void extraction_returnsStructuredValuesWithDocReferences() {
        List<SyntheticFilingEvidence> evidence = repository.search(
                "Acme operating income and net sales", "ACME", null, 2021, 2021, "annual_report");

        List<ExtractedFinancialValue> values = tool.extractFinancialValues(
                evidence, List.of("operatingIncome", "netSales"));

        assertThat(values).hasSize(2);
        assertThat(values)
                .extracting(ExtractedFinancialValue::field)
                .containsExactly("operatingIncome", "netSales");
        assertThat(values)
                .allSatisfy(value -> {
                    assertThat(value.status()).isEqualTo("present");
                    assertThat(value.docId()).isEqualTo("ACME-2021-ANNUAL");
                });
    }

    @Test
    void extraction_representsMissingFieldsExplicitly() {
        List<SyntheticFilingEvidence> evidence = repository.search(
                "Acme unknown field", "ACME", null, 2021, 2021, "annual_report");

        List<ExtractedFinancialValue> values = tool.extractFinancialValues(evidence, List.of("freeCashFlow"));

        assertThat(values).hasSize(1);
        assertThat(values.get(0).status()).isEqualTo("missing");
        assertThat(values.get(0).value()).isNull();
    }
}

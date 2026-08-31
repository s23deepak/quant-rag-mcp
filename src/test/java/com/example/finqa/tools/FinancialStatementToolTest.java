package com.example.finqa.tools;

import com.example.finqa.external.FinancialStatementResult;
import com.example.finqa.support.FixtureFinancialStatementProvider;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialStatementToolTest {

    @Test
    void getFinancialStatements_returnsProviderRowsAndStatus() {
        FinancialStatementTool tool = new FinancialStatementTool(
                FixtureFinancialStatementProvider.appleAndMicrosoft(),
                new SimpleMeterRegistry());

        FinancialStatementResult result = tool.getFinancialStatements(
                "AAPL", "Apple Inc.", 2021, 2023, "income_statement", "annual");

        assertThat(result.status()).isEqualTo("ok");
        assertThat(result.rows()).hasSize(3);
        assertThat(result.rows().get(0).fiscalYear()).isEqualTo(2021);
        assertThat(result.rows().get(0).revenue()).isEqualTo(365817.0);
    }
}

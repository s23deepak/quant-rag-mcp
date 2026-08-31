package com.example.finqa.external;

import com.example.finqa.support.FixtureFinancialStatementProvider;
import com.example.finqa.tools.FinancialStatementTool;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FundamentalsControllerTest {

    @Test
    void statements_delegatesToFinancialStatementTool() {
        FundamentalsController controller = new FundamentalsController(new FinancialStatementTool(
                FixtureFinancialStatementProvider.appleAndMicrosoft(),
                new SimpleMeterRegistry()));

        FinancialStatementResult result = controller.statements(
                "MSFT", "Microsoft", 2021, 2023, "income_statement", "annual");

        assertThat(result.status()).isEqualTo("ok");
        assertThat(result.rows())
                .extracting(FinancialStatementRow::fiscalYear)
                .containsExactly(2021, 2022, 2023);
    }
}

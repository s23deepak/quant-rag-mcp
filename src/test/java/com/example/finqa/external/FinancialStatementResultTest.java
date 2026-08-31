package com.example.finqa.external;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialStatementResultTest {

    @Test
    void constructor_sortsRowsByFiscalYearAscendingAndKeepsNulls() {
        FinancialStatementRow row2023 = row(2023, 114301.0);
        FinancialStatementRow row2021 = row(2021, null);

        FinancialStatementResult result = FinancialStatementResult.success(
                "Fixture",
                "ok",
                FinancialStatementRequest.annualIncomeStatement("AAPL", "Apple", 2021, 2023),
                List.of(row2023, row2021),
                List.of("operatingIncome"));

        assertThat(result.status()).isEqualTo("partial");
        assertThat(result.rows())
                .extracting(FinancialStatementRow::fiscalYear)
                .containsExactly(2021, 2023);
        assertThat(result.rows().get(0).operatingIncome()).isNull();
        assertThat(result.missingFields()).containsExactly("operatingIncome");
    }

    private FinancialStatementRow row(Integer fiscalYear, Double operatingIncome) {
        return new FinancialStatementRow("Fixture", "Apple Inc.", "AAPL", "NASDAQ", fiscalYear,
                fiscalYear + "-09-30", "USD", "fixture", "ok", "ok",
                100.0, null, operatingIncome, 50.0, 60.0, 1.0);
    }
}

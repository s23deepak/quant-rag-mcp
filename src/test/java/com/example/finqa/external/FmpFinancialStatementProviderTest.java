package com.example.finqa.external;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

class FmpFinancialStatementProviderTest {

    @Test
    void parseIncomeStatementResponse_mapsAndFiltersAnnualRows() {
        String body = """
                [
                  {
                    "date": "2023-09-30",
                    "symbol": "AAPL",
                    "reportedCurrency": "USD",
                    "revenue": 383285,
                    "operatingIncome": 114301,
                    "netIncome": 96995,
                    "ebitda": 125820,
                    "eps": 6.13
                  },
                  {
                    "date": "2020-09-26",
                    "symbol": "AAPL",
                    "reportedCurrency": "USD",
                    "revenue": 274515,
                    "operatingIncome": 66288
                  },
                  {
                    "date": "2021-09-25",
                    "symbol": "AAPL",
                    "reportedCurrency": "USD",
                    "revenue": 365817,
                    "operatingIncome": 108949,
                    "netIncome": 94680,
                    "ebitda": 120233,
                    "eps": 5.61
                  }
                ]
                """;

        FinancialStatementResult result = FmpFinancialStatementProvider.parseIncomeStatementResponse(
                FinancialStatementRequest.annualIncomeStatement("AAPL", "Apple Inc.", 2021, 2023),
                body,
                new ObjectMapper());

        assertThat(result.status()).isEqualTo("ok");
        assertThat(result.rows())
                .extracting(FinancialStatementRow::fiscalYear)
                .containsExactly(2021, 2023);
        FinancialStatementRow row2023 = result.rows().get(1);
        assertThat(row2023.revenue()).isEqualTo(383285.0);
        assertThat(row2023.operatingIncome()).isEqualTo(114301.0);
        assertThat(row2023.netIncome()).isEqualTo(96995.0);
        assertThat(row2023.ebitda()).isEqualTo(125820.0);
        assertThat(row2023.eps()).isEqualTo(6.13);
        assertThat(row2023.reportedCurrency()).isEqualTo("USD");
        assertThat(row2023.sourceLabel()).contains("FMP");
    }

    @Test
    void parseIncomeStatementResponse_returnsMissingYearsForEmptyFilteredRange() {
        String body = """
                [
                  {"date": "2020-09-26", "symbol": "AAPL", "revenue": 274515, "operatingIncome": 66288}
                ]
                """;

        FinancialStatementResult result = FmpFinancialStatementProvider.parseIncomeStatementResponse(
                FinancialStatementRequest.annualIncomeStatement("AAPL", "Apple Inc.", 2021, 2023),
                body,
                new ObjectMapper());

        assertThat(result.status()).isEqualTo("missing_years");
        assertThat(result.rows()).isEmpty();
    }

    @Test
    void incomeStatements_returnsNeedsConfigurationWhenApiKeyIsBlank() {
        FmpFinancialStatementProvider provider = new FmpFinancialStatementProvider(
                RestClient.builder().baseUrl("http://localhost").build(),
                new ObjectMapper(),
                new SimpleMeterRegistry(),
                "");

        FinancialStatementResult result = provider.incomeStatements(
                FinancialStatementRequest.annualIncomeStatement("AAPL", "Apple Inc.", 2021, 2023));

        assertThat(result.status()).isEqualTo("needs_configuration");
        assertThat(result.message()).contains("FMP_API_KEY");
        assertThat(result.message()).doesNotContain("apikey=");
    }

    @Test
    void parseHttpResponse_returnsUnauthorizedWithoutLeakingConfiguredKey() {
        FmpFinancialStatementProvider provider = new FmpFinancialStatementProvider(
                RestClient.builder().baseUrl("http://localhost").build(),
                new ObjectMapper(),
                new SimpleMeterRegistry(),
                "secret-key");

        FinancialStatementResult result = provider.parseHttpResponse(
                FinancialStatementRequest.annualIncomeStatement("AAPL", "Apple Inc.", 2021, 2023),
                HttpStatus.UNAUTHORIZED,
                "{\"Error Message\":\"bad key\"}");

        assertThat(result.status()).isEqualTo("needs_configuration");
        assertThat(result.message()).doesNotContain("secret-key");
        assertThat(result.message()).doesNotContain("bad key");
    }

    @Test
    void parseSymbolSearchResponse_mapsFmpSearchRows() {
        FmpFinancialStatementProvider provider = new FmpFinancialStatementProvider(
                RestClient.builder().baseUrl("http://localhost").build(),
                new ObjectMapper(),
                new SimpleMeterRegistry(),
                "secret-key");

        var matches = provider.parseSymbolSearchResponse("Nokia", HttpStatus.OK, """
                [
                  {
                    "symbol": "NOK",
                    "name": "Nokia Oyj",
                    "currency": "USD",
                    "exchangeFullName": "New York Stock Exchange",
                    "exchange": "NYSE"
                  }
                ]
                """);

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).symbol()).isEqualTo("NOK");
        assertThat(matches.get(0).company()).isEqualTo("Nokia Oyj");
        assertThat(matches.get(0).provider()).isEqualTo("FMP");
        assertThat(matches.get(0).status()).isEqualTo("resolved");
        assertThat(matches.get(0).confidence()).isGreaterThan(0.85);
    }
}

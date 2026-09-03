package com.example.finqa.support;

import java.util.List;

import com.example.finqa.external.CompanySymbolMatch;
import com.example.finqa.external.FinancialStatementProvider;
import com.example.finqa.external.FinancialStatementRequest;
import com.example.finqa.external.FinancialStatementResult;
import com.example.finqa.external.FinancialStatementRow;

public class FixtureFinancialStatementProvider implements FinancialStatementProvider {

    private final List<FinancialStatementRow> rows;

    public FixtureFinancialStatementProvider(List<FinancialStatementRow> rows) {
        this.rows = List.copyOf(rows);
    }

    public static FixtureFinancialStatementProvider appleAndMicrosoft() {
        return new FixtureFinancialStatementProvider(List.of(
                row("Apple Inc.", "AAPL", 2021, "2021-09-25", 365817.0, 108949.0, 94680.0, 120233.0, 5.61),
                row("Apple Inc.", "AAPL", 2022, "2022-09-24", 394328.0, 119437.0, 99803.0, 130541.0, 6.11),
                row("Apple Inc.", "AAPL", 2023, "2023-09-30", 383285.0, 114301.0, 96995.0, 125820.0, 6.13),
                row("Microsoft Corporation", "MSFT", 2021, "2021-06-30", 168088.0, 69916.0, 61271.0, 85134.0, 8.05),
                row("Microsoft Corporation", "MSFT", 2022, "2022-06-30", 198270.0, 83383.0, 72738.0, 97843.0, 9.65),
                row("Microsoft Corporation", "MSFT", 2023, "2023-06-30", 211915.0, 88523.0, 72361.0, 102384.0, 9.68)));
    }

    public static FixtureFinancialStatementProvider appleAndPartialMicrosoft() {
        return new FixtureFinancialStatementProvider(List.of(
                row("Apple Inc.", "AAPL", 2021, "2021-09-25", 365817.0, 108949.0, 94680.0, 120233.0, 5.61),
                row("Apple Inc.", "AAPL", 2022, "2022-09-24", 394328.0, 119437.0, 99803.0, 130541.0, 6.11),
                row("Apple Inc.", "AAPL", 2023, "2023-09-30", 383285.0, 114301.0, 96995.0, 125820.0, 6.13),
                row("Microsoft Corporation", "MSFT", 2022, "2022-06-30", 198270.0, 83383.0, 72738.0, 97843.0, 9.65),
                row("Microsoft Corporation", "MSFT", 2023, "2023-06-30", 211915.0, 88523.0, 72361.0, 102384.0, 9.68)));
    }

    public static FixtureFinancialStatementProvider nokiaWithAmbiguousNameSearch() {
        return new FixtureFinancialStatementProvider(List.of(
                row("Nokia Oyj", "NOK", 2021, "2021-12-31", 22202.0, 2158.0, 1623.0, 3370.0, 0.39),
                row("Nokia Oyj", "NOK", 2022, "2022-12-31", 24911.0, 2318.0, 4281.0, 3631.0, 1.21),
                row("Nokia Oyj", "NOK", 2023, "2023-12-31", 22258.0, 1546.0, 679.0, 2862.0, 0.12))) {
            @Override
            public List<CompanySymbolMatch> searchSymbols(String query) {
                if ("Nokia".equalsIgnoreCase(query)) {
                    return List.of(
                            new CompanySymbolMatch("Nokia Oyj", "NOKBF", "OTC", name(), "resolved",
                                    0.95, "Fixture candidate."),
                            new CompanySymbolMatch("Nokia Oyj", "NOK", "NYSE", name(), "resolved",
                                    0.91, "Fixture candidate."));
                }
                return super.searchSymbols(query);
            }
        };
    }

    public static FixtureFinancialStatementProvider openAiTickerCollision() {
        return new FixtureFinancialStatementProvider(List.of()) {
            @Override
            public List<CompanySymbolMatch> searchSymbols(String query) {
                if ("OpenAI".equalsIgnoreCase(query)) {
                    return List.of(new CompanySymbolMatch(
                            "One AI Inc.",
                            "OAIW",
                            "NASDAQ",
                            name(),
                            "resolved",
                            0.95,
                            "Fixture candidate that should not be accepted for OpenAI."));
                }
                return super.searchSymbols(query);
            }
        };
    }

    @Override
    public String name() {
        return "Fixture";
    }

    @Override
    public List<CompanySymbolMatch> searchSymbols(String query) {
        return List.of();
    }

    @Override
    public FinancialStatementResult incomeStatements(FinancialStatementRequest request) {
        List<FinancialStatementRow> matches = rows.stream()
                .filter(row -> row.symbol().equalsIgnoreCase(request.symbol()))
                .filter(row -> request.startYear() == null || row.fiscalYear() >= request.startYear())
                .filter(row -> request.endYear() == null || row.fiscalYear() <= request.endYear())
                .toList();
        if (matches.isEmpty()) {
            return FinancialStatementResult.unavailable(name(), "missing_years",
                    "No fixture rows matched " + request.symbol() + ".", request);
        }
        return FinancialStatementResult.success(name(), "Fixture rows retrieved.", request, matches, List.of());
    }

    private static FinancialStatementRow row(
            String company,
            String symbol,
            Integer fiscalYear,
            String fiscalDate,
            Double revenue,
            Double operatingIncome,
            Double netIncome,
            Double ebitda,
            Double eps) {
        return new FinancialStatementRow("Fixture", company, symbol, "NASDAQ", fiscalYear, fiscalDate, "USD",
                "fixture income statement", "ok", "Fixture annual income statement row.",
                revenue, null, operatingIncome, netIncome, ebitda, eps);
    }
}

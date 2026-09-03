package com.example.finqa.external;

import java.util.Map;

import com.example.finqa.support.FixtureFinancialStatementProvider;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CompanySymbolResolverTest {

    @Test
    void resolve_usesExplicitTickerWithoutProviderGuessing() {
        CompanySymbolMatch match = new CompanySymbolResolver(
                Map.of("apple", "AAPL"),
                FixtureFinancialStatementProvider.appleAndMicrosoft())
                .resolve("MSFT");

        assertThat(match.status()).isEqualTo("resolved");
        assertThat(match.symbol()).isEqualTo("MSFT");
        assertThat(match.message()).contains("Explicit ticker");
    }

    @Test
    void resolve_usesDeterministicAliasForApple() {
        CompanySymbolMatch match = new CompanySymbolResolver(
                Map.of("apple", "AAPL"),
                FixtureFinancialStatementProvider.appleAndMicrosoft())
                .resolve("Apple");

        assertThat(match.status()).isEqualTo("resolved");
        assertThat(match.symbol()).isEqualTo("AAPL");
        assertThat(match.confidence()).isGreaterThan(0.9);
    }

    @Test
    void resolve_doesNotGuessAudiTicker() {
        CompanySymbolMatch match = new CompanySymbolResolver(
                Map.of("apple", "AAPL"),
                FixtureFinancialStatementProvider.appleAndMicrosoft())
                .resolve("Audi");

        assertThat(match.status()).isEqualTo("missing_symbol");
        assertThat(match.symbol()).isNull();
        assertThat(match.message()).contains("official-publication data");
    }

    @Test
    void resolve_doesNotGuessTickerForOpenAi() {
        CompanySymbolMatch match = new CompanySymbolResolver(
                Map.of(),
                FixtureFinancialStatementProvider.openAiTickerCollision())
                .resolve("OpenAI");

        assertThat(match.status()).isEqualTo("missing_symbol");
        assertThat(match.symbol()).isNull();
        assertThat(match.message()).contains("not publicly traded");
    }

    @Test
    void resolve_usesDeterministicAliasForSamsung() {
        CompanySymbolMatch match = new CompanySymbolResolver(
                Map.of("samsung", "005930.KS"),
                FixtureFinancialStatementProvider.appleAndMicrosoft())
                .resolve("samsung");

        assertThat(match.status()).isEqualTo("resolved");
        assertThat(match.symbol()).isEqualTo("005930.KS");
    }
}

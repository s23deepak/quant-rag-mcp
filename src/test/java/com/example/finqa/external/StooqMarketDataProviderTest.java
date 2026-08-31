package com.example.finqa.external;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StooqMarketDataProviderTest {

    @Test
    void parseStooqCsv_returnsLatestQuote() {
        MarketQuote quote = StooqMarketDataProvider.parseStooqCsv(
                "AAPL",
                "AAPL.US,2026-08-28,22:00:09,230.10,232.34,229.20,231.59,123456");

        assertThat(quote.symbol()).isEqualTo("AAPL");
        assertThat(quote.price()).isEqualTo(231.59);
        assertThat(quote.currency()).isEqualTo("USD");
        assertThat(quote.source()).isEqualTo("Stooq");
        assertThat(quote.asOf()).isEqualTo("2026-08-28T22:00:09");
        assertThat(quote.freshness()).contains("latest available");
        assertThat(quote.status()).isEqualTo("ok");
    }

    @Test
    void parseStooqCsv_returnsUnavailableForNoData() {
        MarketQuote quote = StooqMarketDataProvider.parseStooqCsv(
                "UNKNOWN",
                "UNKNOWN.US,N/D,N/D,N/D,N/D,N/D,N/D,N/D");

        assertThat(quote.status()).isEqualTo("unavailable");
        assertThat(quote.price()).isNull();
        assertThat(quote.message()).contains("No quote was available");
    }
}

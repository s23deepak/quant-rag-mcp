package com.example.finqa.tools;

import com.example.finqa.external.MarketDataProvider;
import com.example.finqa.external.MarketQuote;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarketDataToolTest {

    @Test
    void getMarketQuote_returnsProviderQuoteAndRecordsMetric() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MarketDataProvider provider = symbol -> new MarketQuote(
                symbol,
                231.59,
                "USD",
                "test-provider",
                "2026-08-28T22:00:09",
                "latest available; may be delayed",
                "ok",
                "test quote");
        MarketDataTool tool = new MarketDataTool(provider, meterRegistry);

        MarketQuote quote = tool.getMarketQuote("AAPL");

        assertThat(quote.symbol()).isEqualTo("AAPL");
        assertThat(quote.price()).isEqualTo(231.59);
        assertThat(quote.freshness()).contains("delayed");
        assertThat(meterRegistry.counter("mcp.tool.calls", "tool", "get-market-quote").count()).isEqualTo(1.0);
    }
}

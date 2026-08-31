package com.example.finqa.tools;

import com.example.finqa.external.MarketDataProvider;
import com.example.finqa.external.MarketQuote;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class MarketDataTool {

    private final MarketDataProvider marketDataProvider;
    private final MeterRegistry meterRegistry;

    public MarketDataTool(MarketDataProvider marketDataProvider, MeterRegistry meterRegistry) {
        this.marketDataProvider = marketDataProvider;
        this.meterRegistry = meterRegistry;
    }

    @McpTool(
        name = "get-market-quote",
        description = "Retrieves the latest available market quote for a ticker symbol from an external source. " +
                      "The returned quote includes source, timestamp, freshness, and status metadata. " +
                      "Treat no-key public data as latest available or delayed, not guaranteed real-time."
    )
    public MarketQuote getMarketQuote(
            @McpToolParam(description = "Ticker symbol, such as AAPL, MSFT, GOOG, or TSLA", required = true)
            String symbol) {

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            MarketQuote quote = marketDataProvider.latestQuote(symbol);
            meterRegistry.counter("mcp.tool.calls", "tool", "get-market-quote").increment();
            return quote;
        } finally {
            sample.stop(meterRegistry.timer("mcp.tool.duration", "tool", "get-market-quote"));
        }
    }
}

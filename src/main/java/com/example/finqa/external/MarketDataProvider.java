package com.example.finqa.external;

public interface MarketDataProvider {

    MarketQuote latestQuote(String symbol);
}

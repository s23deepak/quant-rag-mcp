package com.example.finqa.external;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class YahooMarketDataProviderTest {

    @Test
    void parseYahooChartResponse_returnsLatestMarketQuoteFromMeta() {
        String body = """
                {
                  "chart": {
                    "result": [
                      {
                        "meta": {
                          "currency": "USD",
                          "symbol": "MSFT",
                          "regularMarketTime": 1787947201,
                          "regularMarketPrice": 513.53
                        },
                        "indicators": {
                          "quote": [
                            {
                              "close": [512.10, 513.53]
                            }
                          ]
                        }
                      }
                    ],
                    "error": null
                  }
                }
                """;

        MarketQuote quote = YahooMarketDataProvider.parseYahooChartResponse("MSFT", body);

        assertThat(quote.symbol()).isEqualTo("MSFT");
        assertThat(quote.price()).isEqualTo(513.53);
        assertThat(quote.currency()).isEqualTo("USD");
        assertThat(quote.source()).isEqualTo("Yahoo Finance");
        assertThat(quote.asOf()).isEqualTo("2026-08-28T20:00:01Z");
        assertThat(quote.freshness()).contains("latest available");
        assertThat(quote.status()).isEqualTo("ok");
    }

    @Test
    void parseYahooChartResponse_fallsBackToLatestClose() {
        String body = """
                {
                  "chart": {
                    "result": [
                      {
                        "meta": {
                          "currency": "USD",
                          "symbol": "GOOG",
                          "regularMarketTime": 1787947201
                        },
                        "indicators": {
                          "quote": [
                            {
                              "close": [342.10, null, 342.88]
                            }
                          ]
                        }
                      }
                    ],
                    "error": null
                  }
                }
                """;

        MarketQuote quote = YahooMarketDataProvider.parseYahooChartResponse("GOOG", body);

        assertThat(quote.symbol()).isEqualTo("GOOG");
        assertThat(quote.price()).isEqualTo(342.88);
        assertThat(quote.status()).isEqualTo("ok");
    }
}

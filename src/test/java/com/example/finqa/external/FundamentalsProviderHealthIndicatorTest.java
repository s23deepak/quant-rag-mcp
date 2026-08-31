package com.example.finqa.external;

import org.junit.jupiter.api.Test;

import org.springframework.boot.health.contributor.Health;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class FundamentalsProviderHealthIndicatorTest {

    @Test
    void health_reportsDisabledProviderWithoutSecrets() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("fundamentals.provider", "fmp")
                .withProperty("fundamentals.fmp.api-key", "");

        Health health = new FundamentalsProviderHealthIndicator(environment).health();

        assertThat(health.getDetails()).containsEntry("provider", "fmp");
        assertThat(health.getDetails()).containsEntry("configured", false);
        assertThat(health.getDetails()).containsEntry("status", "needs_configuration");
        assertThat(health.getDetails().toString()).doesNotContain("api-key");
    }
}

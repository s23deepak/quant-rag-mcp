package com.example.finqa.external;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component("fundamentalsProvider")
public class FundamentalsProviderHealthIndicator implements HealthIndicator {

    private final Environment environment;

    public FundamentalsProviderHealthIndicator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public Health health() {
        String provider = environment.getProperty("fundamentals.provider", "fmp");
        boolean configured = !environment.getProperty("fundamentals.fmp.api-key", "").isBlank();
        return Health.up()
                .withDetail("provider", provider)
                .withDetail("configured", configured)
                .withDetail("status", configured ? "enabled" : "needs_configuration")
                .build();
    }
}

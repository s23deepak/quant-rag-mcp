package com.example.finqa.external;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class FundamentalsProviderStartupLogger implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(FundamentalsProviderStartupLogger.class);

    private final Environment environment;

    public FundamentalsProviderStartupLogger(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String provider = environment.getProperty("fundamentals.provider", "fmp");
        boolean configured = !environment.getProperty("fundamentals.fmp.api-key", "").isBlank();
        logger.info("Fundamentals provider {} is {}.", provider, configured ? "enabled" : "disabled");
    }
}

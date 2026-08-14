package com.example.finqa.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Explicit Jackson configuration.
 *
 * <p>Spring Boot 4 does not auto-configure an {@link ObjectMapper} bean by default
 * unless {@code spring-boot-starter-json} is on the classpath. We use
 * {@code jackson-databind} directly and declare the bean here to avoid relying on
 * auto-configuration.</p>
 */
@Configuration
public class JacksonConfig {

    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }
}

package com.insuretech.claims.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Single time source so tests can substitute a fixed or adjustable clock. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}

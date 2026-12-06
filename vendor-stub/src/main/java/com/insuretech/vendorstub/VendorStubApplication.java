package com.insuretech.vendorstub;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Stand-in for the messaging vendor: POST /messages with idempotency, random 503s, latency and rate limiting. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class VendorStubApplication {

    public static void main(String[] args) {
        SpringApplication.run(VendorStubApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}

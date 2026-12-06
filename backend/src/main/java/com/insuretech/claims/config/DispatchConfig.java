package com.insuretech.claims.config;

import com.insuretech.claims.dispatch.SlidingWindowLimiter;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DispatchConfig {

    /** The vendor allows 5 requests/second; we stay under it at 4. */
    @Bean
    SlidingWindowLimiter vendorSendLimiter(Clock clock) {
        return new SlidingWindowLimiter(4, clock);
    }
}

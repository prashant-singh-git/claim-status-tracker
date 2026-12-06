package com.insuretech.claims.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns the background dispatcher on. Tests switch it off (app.dispatcher.enabled=false) and drive it by hand. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.dispatcher.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}

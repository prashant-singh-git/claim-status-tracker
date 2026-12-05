package com.insuretech.claims.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under the {@code app.*} prefix (see application.yml). */
@ConfigurationProperties(prefix = "app")
public record AppProperties(String trackerBaseUrl, String vendorBaseUrl, int vendorTimeoutMs) {
}

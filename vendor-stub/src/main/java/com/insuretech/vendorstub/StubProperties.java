package com.insuretech.vendorstub;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Vendor behaviour knobs; the admin API changes them at runtime so a demo can break the vendor on purpose. */
@ConfigurationProperties(prefix = "stub")
public class StubProperties {

    private volatile double failureRate = 0.2;
    private volatile int minLatencyMs = 200;
    private volatile int maxLatencyMs = 3000;
    private volatile int rateLimitPerSec = 5;
    private volatile int idempotencyTtlHours = 24;

    public double getFailureRate() { return failureRate; }
    public void setFailureRate(double failureRate) { this.failureRate = failureRate; }
    public int getMinLatencyMs() { return minLatencyMs; }
    public void setMinLatencyMs(int minLatencyMs) { this.minLatencyMs = minLatencyMs; }
    public int getMaxLatencyMs() { return maxLatencyMs; }
    public void setMaxLatencyMs(int maxLatencyMs) { this.maxLatencyMs = maxLatencyMs; }
    public int getRateLimitPerSec() { return rateLimitPerSec; }
    public void setRateLimitPerSec(int rateLimitPerSec) { this.rateLimitPerSec = rateLimitPerSec; }
    public int getIdempotencyTtlHours() { return idempotencyTtlHours; }
    public void setIdempotencyTtlHours(int idempotencyTtlHours) { this.idempotencyTtlHours = idempotencyTtlHours; }
}

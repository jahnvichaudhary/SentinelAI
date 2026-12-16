package com.sentinelai.detector;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "sentinel.detector")
public record DetectorProperties(
        @DefaultValue("3.5") double zThreshold,
        @DefaultValue("30") int warmupSamples,
        @DefaultValue("3") int consecutiveBreaches,
        @DefaultValue("0.05") double alpha,
        @DefaultValue("60") int cooldownSeconds) {}

package com.sentinelai.common;

import java.time.Instant;

public record AnomalyEvent(String id, String service, String metric, double value, double expected,
                           double score, Severity severity, Instant timestamp) {}

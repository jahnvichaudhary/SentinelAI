package com.sentinelai.common;

import java.time.Instant;

public record MetricEvent(String service, String metric, double value, Instant timestamp) {}

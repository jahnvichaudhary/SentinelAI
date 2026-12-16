package com.sentinelai.common;

import java.time.Instant;

public record LogEvent(String service, String level, String message, String traceId, Instant timestamp) {}

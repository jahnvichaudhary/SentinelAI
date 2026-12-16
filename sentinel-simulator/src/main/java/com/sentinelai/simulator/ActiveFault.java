package com.sentinelai.simulator;

import java.time.Instant;

public record ActiveFault(FaultType type, Instant since) {}

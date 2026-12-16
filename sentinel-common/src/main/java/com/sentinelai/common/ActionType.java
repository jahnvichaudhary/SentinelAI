package com.sentinelai.common;

/** Remediation actions the platform knows how to propose and execute. */
public enum ActionType {
    RESTART_SERVICE,
    SCALE_UP,
    ROLLBACK_DEPLOYMENT,
    FAILOVER_DATABASE,
    CLEAR_CACHE,
    ENABLE_CIRCUIT_BREAKER,
    NO_OP
}

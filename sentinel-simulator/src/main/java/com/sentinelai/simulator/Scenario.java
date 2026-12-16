package com.sentinelai.simulator;

import static com.sentinelai.common.ServiceTopology.DB;
import static com.sentinelai.common.ServiceTopology.INVENTORY;
import static com.sentinelai.common.ServiceTopology.ORDER;
import static com.sentinelai.common.ServiceTopology.PAYMENT;

import java.util.List;

/** Pre-built failure scenarios, including multi-service failures. */
public enum Scenario {
    DB_SLOWDOWN("Postgres slow queries and lock contention",
            List.of(new Injection(DB, FaultType.LATENCY_SPIKE))),
    DB_CONNECTION_EXHAUSTION("Postgres connection pool exhaustion",
            List.of(new Injection(DB, FaultType.CONNECTION_EXHAUSTION))),
    PAYMENT_OUTAGE("payment-service crashes and stops answering",
            List.of(new Injection(PAYMENT, FaultType.DOWN))),
    BAD_DEPLOYMENT("Faulty release of payment-service throws errors",
            List.of(new Injection(PAYMENT, FaultType.ERROR_BURST))),
    ORDER_MEMORY_LEAK("order-service leaks heap memory until OOM",
            List.of(new Injection(ORDER, FaultType.MEMORY_LEAK))),
    INVENTORY_CPU_SATURATION("inventory-service CPU saturation",
            List.of(new Injection(INVENTORY, FaultType.CPU_SATURATION))),
    CASCADING_FAILURE("Multi-service failure: DB connection exhaustion + order-service memory leak",
            List.of(new Injection(DB, FaultType.CONNECTION_EXHAUSTION),
                    new Injection(ORDER, FaultType.MEMORY_LEAK)));

    public record Injection(String service, FaultType type) {}

    private final String description;
    private final List<Injection> injections;

    Scenario(String description, List<Injection> injections) {
        this.description = description;
        this.injections = injections;
    }

    public String description() { return description; }
    public List<Injection> injections() { return injections; }
}

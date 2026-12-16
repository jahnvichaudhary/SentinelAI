package com.sentinelai.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ServiceTopologyTest {

    @Test
    void originIsDeepestAffectedDependency() {
        Set<String> affected = Set.of("api-gateway", "order-service", "postgres-db");
        assertThat(ServiceTopology.originCandidates(affected)).containsExactly("postgres-db");
    }

    @Test
    void independentFailuresAreAllOrigins() {
        Set<String> affected = Set.of("api-gateway", "payment-service", "inventory-service");
        assertThat(ServiceTopology.originCandidates(affected))
                .containsExactlyInAnyOrder("payment-service", "inventory-service");
    }

    @Test
    void dependentsAreResolved() {
        assertThat(ServiceTopology.dependentsOf("postgres-db"))
                .containsExactlyInAnyOrder("inventory-service", "payment-service", "order-service");
    }
}

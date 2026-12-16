package com.sentinelai.common;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Static dependency graph of the simulated production system.
 * Failures propagate from a dependency to every service that depends on it.
 */
public final class ServiceTopology {
    public static final String GATEWAY = "api-gateway";
    public static final String ORDER = "order-service";
    public static final String PAYMENT = "payment-service";
    public static final String INVENTORY = "inventory-service";
    public static final String DB = "postgres-db";

    /** Insertion order is a topological order: dependencies come before dependents. */
    private static final Map<String, List<String>> DEPENDENCIES = new LinkedHashMap<>();

    static {
        DEPENDENCIES.put(DB, List.of());
        DEPENDENCIES.put(INVENTORY, List.of(DB));
        DEPENDENCIES.put(PAYMENT, List.of(DB));
        DEPENDENCIES.put(ORDER, List.of(INVENTORY, DB));
        DEPENDENCIES.put(GATEWAY, List.of(ORDER, PAYMENT));
    }

    private ServiceTopology() {}

    public static List<String> services() {
        return List.copyOf(DEPENDENCIES.keySet());
    }

    public static List<String> dependenciesOf(String service) {
        return DEPENDENCIES.getOrDefault(service, List.of());
    }

    public static List<String> dependentsOf(String service) {
        return DEPENDENCIES.entrySet().stream()
                .filter(e -> e.getValue().contains(service))
                .map(Map.Entry::getKey).toList();
    }

    public static Set<String> transitiveDependencies(String service) {
        Set<String> out = new LinkedHashSet<>();
        Deque<String> queue = new ArrayDeque<>(dependenciesOf(service));
        while (!queue.isEmpty()) {
            String dep = queue.poll();
            if (out.add(dep)) {
                queue.addAll(dependenciesOf(dep));
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /** Affected services none of whose (transitive) dependencies are affected: likely failure origins. */
    public static List<String> originCandidates(Set<String> affected) {
        return services().stream()
                .filter(affected::contains)
                .filter(s -> transitiveDependencies(s).stream().noneMatch(affected::contains))
                .toList();
    }

    /** Human/LLM readable description, e.g. "api-gateway -> order-service, payment-service". */
    public static String describe() {
        return DEPENDENCIES.entrySet().stream()
                .map(e -> e.getKey() + " -> " + (e.getValue().isEmpty() ? "(none)" : String.join(", ", e.getValue())))
                .collect(Collectors.joining("\n"));
    }
}

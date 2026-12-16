package com.sentinelai.simulator;

import com.sentinelai.common.ActionType;
import com.sentinelai.common.Json;
import com.sentinelai.common.LogEvent;
import com.sentinelai.common.MetricEvent;
import com.sentinelai.common.ServiceTopology;
import com.sentinelai.common.Topics;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Simulates a small microservice estate. Every tick it computes metrics for each service
 * (faults + propagation from unhealthy dependencies) and publishes metrics and logs to Kafka.
 */
@Component
public class SimulationEngine {
    private static final Logger log = LoggerFactory.getLogger(SimulationEngine.class);
    private static final String[] METRICS = {"latency_ms", "error_rate", "cpu_percent", "memory_percent"};
    private static final double[] ZERO = new double[4];

    /** Baselines: latency ms, error rate, cpu %, memory %. */
    private static final Map<String, double[]> BASE = Map.of(
            ServiceTopology.DB, new double[]{12, 0.002, 25, 50},
            ServiceTopology.INVENTORY, new double[]{40, 0.004, 30, 55},
            ServiceTopology.PAYMENT, new double[]{60, 0.005, 35, 52},
            ServiceTopology.ORDER, new double[]{80, 0.005, 40, 55},
            ServiceTopology.GATEWAY, new double[]{25, 0.003, 30, 45});

    /** Which remediation actions actually cure which fault. */
    private static final Map<FaultType, Set<ActionType>> FIXES = new EnumMap<>(FaultType.class);

    static {
        FIXES.put(FaultType.LATENCY_SPIKE, EnumSet.of(ActionType.SCALE_UP, ActionType.FAILOVER_DATABASE, ActionType.RESTART_SERVICE));
        FIXES.put(FaultType.CONNECTION_EXHAUSTION, EnumSet.of(ActionType.RESTART_SERVICE, ActionType.FAILOVER_DATABASE, ActionType.SCALE_UP));
        FIXES.put(FaultType.MEMORY_LEAK, EnumSet.of(ActionType.RESTART_SERVICE, ActionType.ROLLBACK_DEPLOYMENT));
        FIXES.put(FaultType.CPU_SATURATION, EnumSet.of(ActionType.SCALE_UP, ActionType.RESTART_SERVICE));
        FIXES.put(FaultType.ERROR_BURST, EnumSet.of(ActionType.ROLLBACK_DEPLOYMENT, ActionType.RESTART_SERVICE));
        FIXES.put(FaultType.DOWN, EnumSet.of(ActionType.RESTART_SERVICE, ActionType.ROLLBACK_DEPLOYMENT, ActionType.FAILOVER_DATABASE));
    }

    private final KafkaTemplate<String, String> kafka;
    private final Random rnd = new Random();
    private final Map<String, List<ActiveFault>> faults = new ConcurrentHashMap<>();
    private volatile Map<String, double[]> current = Map.of();

    public SimulationEngine(KafkaTemplate<String, String> kafka, MeterRegistry registry) {
        this.kafka = kafka;
        for (String svc : ServiceTopology.services()) {
            for (int i = 0; i < METRICS.length; i++) {
                final int idx = i;
                Gauge.builder("sentinel.sim." + METRICS[i].replace("_", "."), this,
                                e -> e.current.getOrDefault(svc, ZERO)[idx])
                        .tag("service", svc).register(registry);
            }
        }
    }

    // ---------------------------------------------------------------- control API

    public synchronized void inject(String service, FaultType type) {
        if (!ServiceTopology.services().contains(service)) {
            throw new IllegalArgumentException("Unknown service: " + service);
        }
        List<ActiveFault> list = new ArrayList<>(faults.getOrDefault(service, List.of()));
        if (list.stream().noneMatch(f -> f.type() == type)) {
            list.add(new ActiveFault(type, Instant.now()));
        }
        faults.put(service, List.copyOf(list));
        log.warn("Injected fault {} into {}", type, service);
    }

    public void run(Scenario scenario) {
        scenario.injections().forEach(i -> inject(i.service(), i.type()));
    }

    public synchronized void reset() {
        faults.clear();
    }

    public synchronized RemediationResult remediate(String service, ActionType action) {
        if (!ServiceTopology.services().contains(service)) {
            throw new IllegalArgumentException("Unknown service: " + service);
        }
        List<ActiveFault> active = faults.getOrDefault(service, List.of());
        if (active.isEmpty()) {
            return new RemediationResult(false, action + " on " + service + ": no active fault on this service");
        }
        List<ActiveFault> remaining = active.stream()
                .filter(f -> !FIXES.getOrDefault(f.type(), Set.of()).contains(action)).toList();
        if (remaining.isEmpty()) {
            faults.remove(service);
        } else {
            faults.put(service, remaining);
        }
        boolean fixed = remaining.size() < active.size();
        String msg = fixed
                ? action + " on " + service + " cured " + (active.size() - remaining.size()) + " fault(s)"
                : action + " on " + service + " had no effect on the active faults " + active.stream().map(f -> f.type().name()).toList();
        log.info(msg);
        return new RemediationResult(fixed, msg);
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String svc : ServiceTopology.services()) {
            double[] v = current.getOrDefault(svc, ZERO);
            Map<String, Object> entry = new LinkedHashMap<>();
            for (int i = 0; i < METRICS.length; i++) {
                entry.put(METRICS[i], Math.round(v[i] * 1000.0) / 1000.0);
            }
            entry.put("faults", faults.getOrDefault(svc, List.of()));
            out.put(svc, entry);
        }
        return out;
    }

    // ---------------------------------------------------------------- simulation loop

    @Scheduled(fixedRateString = "${sentinel.simulator.tick-ms:1000}")
    public void tick() {
        Instant now = Instant.now();
        Map<String, double[]> state = new LinkedHashMap<>();

        for (String svc : ServiceTopology.services()) {
            double[] b = BASE.get(svc);
            double lat = b[0] * (1 + noise(0.08));
            double err = Math.max(0, b[1] * (1 + noise(0.3)));
            double cpu = b[2] * (1 + noise(0.05));
            double mem = b[3] * (1 + noise(0.01));

            List<ActiveFault> own = faults.getOrDefault(svc, List.of());
            for (ActiveFault f : own) {
                long secs = Duration.between(f.since(), now).toSeconds();
                switch (f.type()) {
                    case LATENCY_SPIKE -> { lat *= 8; cpu = Math.min(99, cpu * 1.4); }
                    case CONNECTION_EXHAUSTION -> { lat *= 12; err = Math.min(1, err + 0.45); }
                    case MEMORY_LEAK -> {
                        mem = Math.min(98, mem + secs * 0.9);
                        if (mem > 75) {
                            lat *= 1 + (mem - 75) / 8;
                            cpu = Math.min(99, cpu + (mem - 75));
                        }
                        if (mem >= 95) err = Math.min(1, err + 0.3);
                    }
                    case CPU_SATURATION -> { cpu = 97 + noise(0.02) * 10; lat *= 4; }
                    case ERROR_BURST -> err = Math.min(1, err + 0.35);
                    case DOWN -> { err = 1.0; lat = 5000; cpu = 2; }
                }
            }

            Set<String> impaired = new HashSet<>();
            for (String dep : ServiceTopology.dependenciesOf(svc)) {
                double[] d = state.get(dep);
                double[] db = BASE.get(dep);
                lat += Math.max(0, d[0] - db[0]) * 0.5;
                err = Math.min(1, err + Math.max(0, d[1] - db[1]) * 0.6);
                if (d[0] > db[0] * 3 || d[1] > 0.05) impaired.add(dep);
            }
            lat = Math.min(lat, 30000);
            double[] s = {lat, err, Math.min(cpu, 100), Math.min(mem, 100)};
            state.put(svc, s);

            for (int i = 0; i < METRICS.length; i++) {
                kafka.send(Topics.METRICS, svc, Json.toJson(new MetricEvent(svc, METRICS[i], s[i], now)));
            }
            emitLogs(svc, s, b, own, impaired, now);
        }
        current = Map.copyOf(state);
    }

    // ---------------------------------------------------------------- logs

    private void emitLogs(String svc, double[] s, double[] base, List<ActiveFault> own,
                          Set<String> impaired, Instant now) {
        if (rnd.nextDouble() < 0.35) {
            send(svc, "INFO", "Handled request GET /api/v1/" + svc.split("-")[0]
                    + " status=200 duration=" + (long) s[0] + "ms", now);
        }
        boolean erroring = s[1] > 0.05;
        boolean slow = s[0] > base[0] * 3;
        if (erroring) {
            int n = 1 + (int) (s[1] * 3);
            for (int i = 0; i < n; i++) send(svc, "ERROR", problemMessage(svc, own, impaired, s), now);
        } else if (slow && rnd.nextDouble() < 0.6) {
            send(svc, "WARN", problemMessage(svc, own, impaired, s), now);
        }
    }

    private String problemMessage(String svc, List<ActiveFault> own, Set<String> impaired, double[] s) {
        if (!own.isEmpty()) {
            FaultType t = own.get(rnd.nextInt(own.size())).type();
            return switch (t) {
                case CONNECTION_EXHAUSTION -> "HikariPool-1 - Connection is not available, request timed out after 30000ms (active=50, idle=0, waiting=87)";
                case LATENCY_SPIKE -> "Slow query detected: SELECT * FROM orders WHERE status='PENDING' took " + (long) (s[0] * 40)
                        + "ms (threshold 500ms), waiting on lock relation \"orders\"";
                case MEMORY_LEAK -> s[3] >= 95
                        ? "java.lang.OutOfMemoryError: Java heap space at com.shop.cache.OrderCache.put"
                        : "GC overhead: Full GC took 2.8s, heap " + (int) s[3] + "% used, old gen not reclaimed";
                case CPU_SATURATION -> "Thread pool 'http-nio-exec' exhausted: queue size 1000 reached, rejecting task (cpu=" + (int) s[2] + "%)";
                case ERROR_BURST -> "NullPointerException in PaymentValidator.validate(PaymentValidator.java:88) after deployment v2.14.0";
                case DOWN -> "Health check failed: connection refused on port 8080, process terminated unexpectedly";
            };
        }
        if (!impaired.isEmpty()) {
            String dep = impaired.iterator().next();
            return switch (rnd.nextInt(3)) {
                case 0 -> "Upstream call to " + dep + " failed: read timeout after 3000ms";
                case 1 -> "Upstream call to " + dep + " returned 503 Service Unavailable (retry 3/3)";
                default -> "No circuit breaker open for " + dep + ", request queue growing (latency " + (long) s[0] + "ms)";
            };
        }
        return "Unhandled exception while processing request";
    }

    private void send(String svc, String level, String message, Instant ts) {
        String traceId = String.format("%016x", rnd.nextLong());
        kafka.send(Topics.LOGS, svc, Json.toJson(new LogEvent(svc, level, message, traceId, ts)));
    }

    private double noise(double magnitude) {
        return rnd.nextGaussian() * magnitude;
    }
}

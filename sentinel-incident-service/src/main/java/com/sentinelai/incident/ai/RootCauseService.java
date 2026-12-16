package com.sentinelai.incident.ai;

import com.sentinelai.common.AnomalyEvent;
import com.sentinelai.common.ServiceTopology;
import com.sentinelai.incident.ai.Models.LogAnalysis;
import com.sentinelai.incident.ai.Models.RootCause;
import java.util.Comparator;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

/** Root-cause identification: LLM reasoning over topology + anomalies + logs + RAG context. */
@Service
public class RootCauseService {
    private static final String SYSTEM = """
            You are an expert SRE performing root-cause analysis for a microservice system.
            A failure in a service propagates to every service that depends on it, so the root cause is
            usually the deepest failing dependency, except for resource problems (memory, CPU) which do not
            propagate and therefore belong to the service that shows them. Choose exactly one service as the
            primary root cause and use only the supplied facts. Respond only with JSON fields:
            service, cause (one or two sentences), confidence (0.0 to 1.0) and evidence (3-5 short strings).
            """;

    private final LlmGateway llm;

    public RootCauseService(LlmGateway llm) {
        this.llm = llm;
    }

    public RootCause identify(List<AnomalyEvent> anomalies, LogAnalysis logs, List<String> origins, List<Document> context) {
        String user = """
                SERVICE TOPOLOGY (service -> dependencies):
                %s

                ORIGIN CANDIDATES: %s

                ANOMALIES:
                %s

                LOG ANALYSIS:
                %s
                Patterns: %s

                KNOWLEDGE BASE (runbooks and past incidents):
                %s
                """.formatted(ServiceTopology.describe(), origins, Prompts.anomalies(anomalies),
                logs.summary(), logs.errorPatterns(), Prompts.documents(context));

        RootCause rc = llm.structured(SYSTEM, user, RootCause.class, () -> heuristic(anomalies, origins));
        if (rc.service() == null || !ServiceTopology.services().contains(rc.service())) {
            RootCause h = heuristic(anomalies, origins);
            return new RootCause(h.service(), rc.cause() == null ? h.cause() : rc.cause(),
                    h.confidence(), rc.evidence() == null ? h.evidence() : rc.evidence());
        }
        double conf = Math.max(0, Math.min(1, rc.confidence()));
        return new RootCause(rc.service(), rc.cause(), conf, rc.evidence() == null ? List.of() : rc.evidence());
    }

    static RootCause heuristic(List<AnomalyEvent> anomalies, List<String> origins) {
        String service = origins.stream()
                .max(Comparator.comparingDouble(o -> anomalies.stream()
                        .filter(a -> a.service().equals(o)).mapToDouble(AnomalyEvent::score).max().orElse(0)))
                .orElse(anomalies.isEmpty() ? ServiceTopology.GATEWAY : anomalies.get(0).service());
        List<AnomalyEvent> own = anomalies.stream().filter(a -> a.service().equals(service))
                .sorted(Comparator.comparingDouble(AnomalyEvent::score).reversed()).toList();
        String metric = own.stream().map(AnomalyEvent::metric)
                .filter(m -> m.equals("memory_percent")).findFirst()
                .orElse(own.isEmpty() ? "unknown" : own.get(0).metric());
        double maxErr = own.stream().filter(a -> a.metric().equals("error_rate"))
                .mapToDouble(AnomalyEvent::value).max().orElse(0);
        String cause = switch (metric) {
            case "memory_percent" -> service + " shows steadily rising heap usage consistent with a memory leak.";
            case "cpu_percent" -> service + " is CPU saturated, exhausting its thread pool.";
            case "latency_ms" -> maxErr >= 0.9
                    ? service + " has stopped responding (crash or outage)."
                    : service + " has severely elevated latency, likely slow queries or exhausted connections.";
            case "error_rate" -> service + " is returning a high error rate, likely a faulty release.";
            default -> service + " is the most upstream unhealthy service.";
        };
        double confidence = origins.size() == 1 ? 0.8 : 0.55;
        List<String> evidence = own.stream().limit(4)
                .map(a -> String.format("%s=%.3f vs expected ~%.3f (z=%.1f)", a.metric(), a.value(), a.expected(), a.score()))
                .toList();
        return new RootCause(service, cause, confidence, evidence);
    }
}

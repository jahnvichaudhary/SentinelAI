package com.sentinelai.incident.ai;

import com.sentinelai.common.ActionType;
import com.sentinelai.common.AnomalyEvent;
import com.sentinelai.common.RiskLevel;
import com.sentinelai.common.ServiceTopology;
import com.sentinelai.incident.ai.Models.Proposal;
import com.sentinelai.incident.ai.Models.Proposals;
import com.sentinelai.incident.ai.Models.RootCause;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

/** Intelligent recovery recommendations. Proposals are never executed without human approval. */
@Service
public class RecoveryRecommendationService {
    private static final String SYSTEM = """
            You are an SRE recommending recovery actions. Propose between 1 and 4 remediation actions,
            ordered from lowest to highest risk. Allowed action types: RESTART_SERVICE, SCALE_UP,
            ROLLBACK_DEPLOYMENT, FAILOVER_DATABASE, CLEAR_CACHE, ENABLE_CIRCUIT_BREAKER, NO_OP.
            targetService must be one of the known services. risk is LOW, MEDIUM or HIGH.
            Address every origin candidate listed, prefer runbook guidance, and explain the rationale briefly.
            Respond only with JSON: {"actions":[{type,targetService,description,rationale,risk}]}.
            """;

    private final LlmGateway llm;

    public RecoveryRecommendationService(LlmGateway llm) {
        this.llm = llm;
    }

    public List<Proposal> recommend(RootCause rc, List<AnomalyEvent> anomalies, List<String> origins,
                                    List<String> affected, List<Document> context) {
        String user = """
                SERVICES: %s
                AFFECTED: %s
                ORIGIN CANDIDATES (all need attention): %s
                PRIMARY ROOT CAUSE: %s - %s (confidence %.2f)
                ANOMALIES:
                %s

                KNOWLEDGE BASE:
                %s
                """.formatted(ServiceTopology.services(), affected, origins, rc.service(), rc.cause(),
                rc.confidence(), Prompts.anomalies(anomalies), Prompts.documents(context));

        Proposals result = llm.structured(SYSTEM, user, Proposals.class,
                () -> new Proposals(heuristic(origins, anomalies, affected)));
        List<Proposal> cleaned = sanitize(result == null ? null : result.actions(), rc.service());
        return cleaned.isEmpty() ? heuristic(origins, anomalies, affected) : cleaned;
    }

    private static List<Proposal> sanitize(List<Proposal> raw, String defaultService) {
        if (raw == null) return List.of();
        Set<String> known = Set.copyOf(ServiceTopology.services());
        return raw.stream()
                .filter(p -> p != null && p.type() != null)
                .map(p -> new Proposal(p.type(),
                        p.targetService() != null && known.contains(p.targetService()) ? p.targetService() : defaultService,
                        p.description(), p.rationale(), p.risk() == null ? RiskLevel.MEDIUM : p.risk()))
                .limit(4).collect(Collectors.toList());
    }

    static List<Proposal> heuristic(List<String> origins, List<AnomalyEvent> anomalies, List<String> affected) {
        List<Proposal> out = new ArrayList<>();
        for (String svc : origins) {
            Set<String> metrics = anomalies.stream().filter(a -> a.service().equals(svc))
                    .map(AnomalyEvent::metric).collect(Collectors.toSet());
            double maxErr = anomalies.stream().filter(a -> a.service().equals(svc) && a.metric().equals("error_rate"))
                    .mapToDouble(AnomalyEvent::value).max().orElse(0);
            if (metrics.contains("memory_percent")) {
                out.add(p(ActionType.RESTART_SERVICE, svc, "Rolling restart of " + svc + " to reclaim leaked heap",
                        "Heap grows steadily; a restart clears it while the leak is investigated", RiskLevel.MEDIUM));
                out.add(p(ActionType.ROLLBACK_DEPLOYMENT, svc, "Roll " + svc + " back to the previous release",
                        "If the leak started with a recent deploy, rollback removes the cause", RiskLevel.HIGH));
            } else if (ServiceTopology.DB.equals(svc)) {
                out.add(p(ActionType.SCALE_UP, svc, "Increase database capacity and connection pool headroom",
                        "Latency and errors indicate saturation or exhausted connections", RiskLevel.LOW));
                out.add(p(ActionType.FAILOVER_DATABASE, svc, "Fail over to the standby database replica",
                        "Moves traffic to a healthy node if the primary stays degraded", RiskLevel.HIGH));
            } else if (maxErr >= 0.9) {
                out.add(p(ActionType.RESTART_SERVICE, svc, "Restart " + svc,
                        "Service is returning errors for all requests, indicating a crash", RiskLevel.MEDIUM));
                out.add(p(ActionType.ROLLBACK_DEPLOYMENT, svc, "Roll back the latest release of " + svc,
                        "Rollback if the crash repeats after restart", RiskLevel.HIGH));
            } else if (metrics.contains("cpu_percent")) {
                out.add(p(ActionType.SCALE_UP, svc, "Add replicas to " + svc,
                        "CPU saturation is relieved by spreading load", RiskLevel.LOW));
                out.add(p(ActionType.RESTART_SERVICE, svc, "Restart " + svc,
                        "Clears stuck threads if scaling is insufficient", RiskLevel.MEDIUM));
            } else if (metrics.contains("error_rate")) {
                out.add(p(ActionType.ROLLBACK_DEPLOYMENT, svc, "Roll back the latest release of " + svc,
                        "Elevated errors without resource pressure suggest a faulty release", RiskLevel.MEDIUM));
                out.add(p(ActionType.RESTART_SERVICE, svc, "Restart " + svc, "Fallback if rollback is not possible", RiskLevel.MEDIUM));
            } else {
                out.add(p(ActionType.SCALE_UP, svc, "Add capacity to " + svc, "Latency is elevated", RiskLevel.LOW));
            }
        }
        if (affected.contains(ServiceTopology.GATEWAY) && affected.size() >= 3) {
            out.add(p(ActionType.ENABLE_CIRCUIT_BREAKER, ServiceTopology.GATEWAY,
                    "Enable circuit breaker on " + ServiceTopology.GATEWAY + " to shed load",
                    "Protects healthy components while the root cause is repaired", RiskLevel.LOW));
        }
        return out.stream().sorted(Comparator.comparing(Proposal::risk)).limit(4).toList();
    }

    private static Proposal p(ActionType t, String svc, String desc, String why, RiskLevel risk) {
        return new Proposal(t, svc, desc, why, risk);
    }
}

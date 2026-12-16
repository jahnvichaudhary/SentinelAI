package com.sentinelai.incident.service;

import com.sentinelai.common.ActionType;
import com.sentinelai.incident.domain.Incident;
import com.sentinelai.incident.domain.IncidentStatus;
import com.sentinelai.incident.domain.RemediationAction;
import com.sentinelai.incident.domain.RemediationStatus;
import com.sentinelai.incident.repo.IncidentRepository;
import com.sentinelai.incident.repo.RemediationActionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Human-approved remediation: nothing executes until an operator approves the specific action. */
@Service
public class RemediationService {
    private static final Logger log = LoggerFactory.getLogger(RemediationService.class);

    public record SimulatorResult(boolean fixed, String message) {}

    private final RemediationActionRepository actions;
    private final IncidentRepository incidents;
    private final RestClient simulator;
    private final Counter approved;
    private final Counter rejected;

    public RemediationService(RemediationActionRepository actions, IncidentRepository incidents,
                              RestClient.Builder restBuilder, MeterRegistry registry,
                              @Value("${sentinel.remediation.simulator-url}") String simulatorUrl) {
        this.actions = actions;
        this.incidents = incidents;
        this.simulator = restBuilder.baseUrl(simulatorUrl).build();
        this.approved = registry.counter("sentinel.remediations.approved");
        this.rejected = registry.counter("sentinel.remediations.rejected");
    }

    public List<RemediationAction> pending() {
        return actions.findByStatus(RemediationStatus.PENDING_APPROVAL);
    }

    public RemediationAction approve(UUID id, String approver, String comment) {
        RemediationAction a = load(id);
        requirePending(a);
        a.status = RemediationStatus.APPROVED;
        a.approvedBy = approver;
        a.approvalComment = comment;
        a.decidedAt = Instant.now();
        actions.save(a);
        approved.increment();
        log.info("Remediation {} ({} on {}) approved by {}", id, a.type, a.targetService, approver);
        return execute(a);
    }

    public RemediationAction reject(UUID id, String approver, String comment) {
        RemediationAction a = load(id);
        requirePending(a);
        a.status = RemediationStatus.REJECTED;
        a.approvedBy = approver;
        a.approvalComment = comment;
        a.decidedAt = Instant.now();
        rejected.increment();
        return actions.save(a);
    }

    private RemediationAction execute(RemediationAction a) {
        try {
            if (a.type == ActionType.NO_OP) {
                a.executionResult = "NO_OP acknowledged by operator";
            } else {
                SimulatorResult r = simulator.post().uri("/api/simulate/remediate")
                        .body(Map.of("service", a.targetService, "action", a.type.name()))
                        .retrieve().body(SimulatorResult.class);
                a.executionResult = (r != null && r.fixed() ? "FIXED: " : "NO EFFECT: ") + (r == null ? "" : r.message());
            }
            a.status = RemediationStatus.EXECUTED;
        } catch (RuntimeException e) {
            a.status = RemediationStatus.FAILED;
            a.executionResult = "Execution failed: " + e.getMessage();
            log.error("Remediation {} failed", a.id, e);
        }
        a.executedAt = Instant.now();
        actions.save(a);

        if (a.status == RemediationStatus.EXECUTED) {
            Incident inc = incidents.findById(a.incident.id).orElseThrow();
            if (inc.status != IncidentStatus.RESOLVED) {
                inc.status = IncidentStatus.REMEDIATING;
                incidents.save(inc);
            }
        }
        return a;
    }

    private RemediationAction load(UUID id) {
        return actions.findById(id).orElseThrow(() -> new NoSuchElementException("Remediation not found: " + id));
    }

    private static void requirePending(RemediationAction a) {
        if (a.status != RemediationStatus.PENDING_APPROVAL) {
            throw new IllegalStateException("Remediation already " + a.status);
        }
    }
}

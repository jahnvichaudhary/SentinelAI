package com.sentinelai.incident.web;

import com.sentinelai.common.Severity;
import com.sentinelai.incident.domain.Incident;
import com.sentinelai.incident.domain.IncidentStatus;
import com.sentinelai.incident.domain.RemediationAction;
import com.sentinelai.incident.domain.RemediationStatus;
import com.sentinelai.incident.rag.InvestigationService;
import com.sentinelai.incident.repo.IncidentRepository;
import com.sentinelai.incident.service.AnalysisPipeline;
import com.sentinelai.incident.service.IncidentManager;
import com.sentinelai.incident.service.RemediationService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class IncidentController {

    public record Decision(String approvedBy, String comment) {}
    public record Question(String question) {}
    public record IncidentSummary(UUID id, String title, IncidentStatus status, Severity severity,
                                  List<String> affectedServices, String rootCauseService, Double confidence,
                                  Instant createdAt, Instant resolvedAt, long pendingActions) {}

    private final IncidentRepository incidents;
    private final IncidentManager manager;
    private final AnalysisPipeline pipeline;
    private final RemediationService remediation;
    private final InvestigationService investigation;

    public IncidentController(IncidentRepository incidents, IncidentManager manager, AnalysisPipeline pipeline,
                              RemediationService remediation, InvestigationService investigation) {
        this.incidents = incidents;
        this.manager = manager;
        this.pipeline = pipeline;
        this.remediation = remediation;
        this.investigation = investigation;
    }

    @GetMapping("/incidents")
    public List<IncidentSummary> list() {
        return incidents.findAllByOrderByCreatedAtDesc().stream().map(i -> new IncidentSummary(
                i.id, i.title, i.status, i.severity, i.services(), i.rootCauseService, i.confidence,
                i.createdAt, i.resolvedAt,
                i.remediations.stream().filter(a -> a.status == RemediationStatus.PENDING_APPROVAL).count())).toList();
    }

    @GetMapping("/incidents/{id}")
    public Incident get(@PathVariable UUID id) {
        return manager.get(id);
    }

    @GetMapping(value = "/incidents/{id}/report", produces = MediaType.TEXT_MARKDOWN_VALUE)
    public String report(@PathVariable UUID id) {
        Incident inc = manager.get(id);
        return inc.report == null ? "# Report not generated yet\n" : inc.report;
    }

    @PostMapping("/incidents/{id}/analyze")
    public Incident reanalyze(@PathVariable UUID id) {
        Incident inc = manager.get(id);
        if (inc.status == IncidentStatus.RESOLVED) throw new IllegalStateException("Incident already resolved");
        pipeline.analyze(id);
        return manager.get(id);
    }

    @PostMapping("/incidents/{id}/investigate")
    public InvestigationService.InvestigationAnswer investigate(@PathVariable UUID id, @RequestBody Question q) {
        if (q == null || q.question() == null || q.question().isBlank()) {
            throw new IllegalArgumentException("question is required");
        }
        return investigation.investigate(manager.get(id), q.question());
    }

    @PostMapping("/incidents/{id}/resolve")
    public Incident resolve(@PathVariable UUID id, @RequestBody(required = false) Decision d) {
        return manager.resolve(id, d == null || d.approvedBy() == null ? "operator" : d.approvedBy());
    }

    @GetMapping("/remediations/pending")
    public List<RemediationAction> pending() {
        return remediation.pending();
    }

    @PostMapping("/remediations/{id}/approve")
    public RemediationAction approve(@PathVariable UUID id, @RequestBody Decision d) {
        return remediation.approve(id, requireApprover(d), d.comment());
    }

    @PostMapping("/remediations/{id}/reject")
    public RemediationAction reject(@PathVariable UUID id, @RequestBody Decision d) {
        return remediation.reject(id, requireApprover(d), d.comment());
    }

    private static String requireApprover(Decision d) {
        if (d == null || d.approvedBy() == null || d.approvedBy().isBlank()) {
            throw new IllegalArgumentException("approvedBy is required: remediation needs a named human approver");
        }
        return d.approvedBy();
    }
}

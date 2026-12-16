package com.sentinelai.incident.service;

import com.sentinelai.common.AnomalyEvent;
import com.sentinelai.common.LogEvent;
import com.sentinelai.common.ServiceTopology;
import com.sentinelai.incident.ai.LogAnalysisService;
import com.sentinelai.incident.ai.Models.LogAnalysis;
import com.sentinelai.incident.ai.Models.Proposal;
import com.sentinelai.incident.ai.Models.RootCause;
import com.sentinelai.incident.ai.Prompts;
import com.sentinelai.incident.ai.RecoveryRecommendationService;
import com.sentinelai.incident.ai.ReportService;
import com.sentinelai.incident.ai.RootCauseService;
import com.sentinelai.incident.domain.Incident;
import com.sentinelai.incident.domain.IncidentStatus;
import com.sentinelai.incident.domain.RemediationAction;
import com.sentinelai.incident.domain.RemediationStatus;
import com.sentinelai.incident.ingest.RecentLogStore;
import com.sentinelai.incident.rag.KnowledgeBase;
import com.sentinelai.incident.repo.IncidentRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

/**
 * Autonomous investigation pipeline:
 * logs -> log analysis -> topology origins -> RAG retrieval -> root cause -> recommendations -> report.
 * It ends in AWAITING_APPROVAL: execution always requires a human.
 */
@Service
public class AnalysisPipeline {
    private static final Logger log = LoggerFactory.getLogger(AnalysisPipeline.class);

    private final IncidentRepository incidents;
    private final IncidentManager manager;
    private final RecentLogStore logs;
    private final LogAnalysisService logAnalysis;
    private final KnowledgeBase knowledge;
    private final RootCauseService rootCauses;
    private final RecoveryRecommendationService recommender;
    private final ReportService reports;
    private final MeterRegistry registry;

    public AnalysisPipeline(IncidentRepository incidents, IncidentManager manager, RecentLogStore logs,
                            LogAnalysisService logAnalysis, KnowledgeBase knowledge, RootCauseService rootCauses,
                            RecoveryRecommendationService recommender, ReportService reports, MeterRegistry registry) {
        this.incidents = incidents;
        this.manager = manager;
        this.logs = logs;
        this.logAnalysis = logAnalysis;
        this.knowledge = knowledge;
        this.rootCauses = rootCauses;
        this.recommender = recommender;
        this.reports = reports;
        this.registry = registry;
    }

    public void analyze(UUID id) {
        Timer.Sample sample = Timer.start(registry);
        Incident inc = manager.get(id);
        inc.status = IncidentStatus.ANALYZING;
        incidents.save(inc);
        log.info("Analysing incident {} affecting {}", id, inc.affectedServices);
        try {
            List<AnomalyEvent> anomalies = manager.anomalies(inc);
            List<String> affected = inc.services();

            Map<String, List<LogEvent>> errorLogs = new LinkedHashMap<>();
            for (String svc : affected) errorLogs.put(svc, logs.recentProblems(svc, Duration.ofMinutes(5), 30));
            LogAnalysis la = logAnalysis.analyze(errorLogs);

            List<String> origins = origins(affected, anomalies);
            List<Document> context = knowledge.retrieve(la.summary() + "\n" + Prompts.anomalies(anomalies), 4);
            RootCause rc = rootCauses.identify(anomalies, la, origins, context);
            List<Proposal> proposals = recommender.recommend(rc, anomalies, origins, affected, context);

            inc = manager.get(id); // refresh: new anomalies may have arrived meanwhile
            inc.logAnalysis = la.summary() + (la.errorPatterns() == null || la.errorPatterns().isEmpty() ? ""
                    : "\n\nError patterns:\n" + la.errorPatterns().stream().map(p -> "- " + p).collect(Collectors.joining("\n")));
            inc.rootCauseService = rc.service();
            inc.rootCause = rc.cause();
            inc.confidence = rc.confidence();
            inc.evidence = rc.evidence() == null ? "" : rc.evidence().stream().map(e -> "- " + e).collect(Collectors.joining("\n"));
            inc.title = rc.service() + ": " + truncate(rc.cause(), 90);

            inc.remediations.removeIf(a -> a.status == RemediationStatus.PENDING_APPROVAL);
            for (Proposal p : proposals) {
                RemediationAction a = new RemediationAction();
                a.incident = inc;
                a.type = p.type();
                a.targetService = p.targetService();
                a.description = p.description();
                a.rationale = p.rationale();
                a.risk = p.risk();
                inc.remediations.add(a);
            }
            inc.analyzedAt = Instant.now();
            inc.status = IncidentStatus.AWAITING_APPROVAL;
            inc.report = reports.generate(inc, null);
            incidents.save(inc);
            log.info("Incident {} analysed: root cause {} ({} proposals awaiting approval)", id, rc.service(), proposals.size());
        } catch (RuntimeException e) {
            log.error("Analysis of incident {} failed", id, e);
            inc = manager.get(id);
            inc.status = IncidentStatus.AWAITING_APPROVAL;
            inc.rootCause = "Automated analysis failed: " + e.getMessage();
            incidents.save(inc);
        } finally {
            sample.stop(registry.timer("sentinel.incident.analysis"));
        }
    }

    /** Topological origins plus services showing CPU/memory anomalies (resource faults never propagate). */
    private static List<String> origins(List<String> affected, List<AnomalyEvent> anomalies) {
        Set<String> out = new LinkedHashSet<>(ServiceTopology.originCandidates(new LinkedHashSet<>(affected)));
        anomalies.stream()
                .filter(a -> a.metric().equals("memory_percent") || a.metric().equals("cpu_percent"))
                .map(AnomalyEvent::service).forEach(out::add);
        return new ArrayList<>(out);
    }

    private static String truncate(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n - 1) + "…";
    }
}

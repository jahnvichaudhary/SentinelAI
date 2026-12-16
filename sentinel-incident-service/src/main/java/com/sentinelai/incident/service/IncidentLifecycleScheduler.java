package com.sentinelai.incident.service;

import com.sentinelai.incident.domain.Incident;
import com.sentinelai.incident.domain.IncidentStatus;
import com.sentinelai.incident.repo.IncidentRepository;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class IncidentLifecycleScheduler {
    private final IncidentRepository incidents;
    private final AnalysisPipeline pipeline;
    private final IncidentManager manager;
    private final Duration quiet;
    private final Duration recovery;

    public IncidentLifecycleScheduler(IncidentRepository incidents, AnalysisPipeline pipeline, IncidentManager manager,
                                      @Value("${sentinel.incident.quiet-period-seconds:15}") long quietSeconds,
                                      @Value("${sentinel.incident.recovery-period-seconds:90}") long recoverySeconds) {
        this.incidents = incidents;
        this.pipeline = pipeline;
        this.manager = manager;
        this.quiet = Duration.ofSeconds(quietSeconds);
        this.recovery = Duration.ofSeconds(recoverySeconds);
    }

    /** Analyse incidents once anomalies have stopped arriving for the quiet period (debounce). */
    @Scheduled(fixedDelay = 5000)
    public void analyzeReady() {
        for (Incident i : incidents.findByStatusAndLastAnomalyAtBefore(IncidentStatus.DETECTED, Instant.now().minus(quiet))) {
            pipeline.analyze(i.id);
        }
    }

    /** Incidents being remediated that stay anomaly-free are auto-resolved (closed loop verification). */
    @Scheduled(fixedDelay = 15000)
    public void autoResolve() {
        for (Incident i : incidents.findByStatusAndLastAnomalyAtBefore(IncidentStatus.REMEDIATING, Instant.now().minus(recovery))) {
            manager.resolve(i.id, "sentinelai-auto-recovery");
        }
    }
}

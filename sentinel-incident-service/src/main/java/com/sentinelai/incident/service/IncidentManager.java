package com.sentinelai.incident.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sentinelai.common.AnomalyEvent;
import com.sentinelai.common.Json;
import com.sentinelai.incident.ai.ReportService;
import com.sentinelai.incident.domain.Incident;
import com.sentinelai.incident.domain.IncidentStatus;
import com.sentinelai.incident.rag.KnowledgeBase;
import com.sentinelai.incident.repo.IncidentRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentManager {
    private static final Logger log = LoggerFactory.getLogger(IncidentManager.class);
    private static final TypeReference<List<AnomalyEvent>> ANOMALIES = new TypeReference<>() {};
    private static final Duration OPEN_WINDOW = Duration.ofMinutes(3);

    private final IncidentRepository incidents;
    private final ReportService reports;
    private final KnowledgeBase knowledge;
    private final Counter created;

    public IncidentManager(IncidentRepository incidents, ReportService reports, KnowledgeBase knowledge,
                           MeterRegistry registry) {
        this.incidents = incidents;
        this.reports = reports;
        this.knowledge = knowledge;
        this.created = registry.counter("sentinel.incidents.created");
        Gauge.builder("sentinel.incidents.open", incidents, r -> r.countByStatusNot(IncidentStatus.RESOLVED))
                .register(registry);
    }

    /** Correlates anomalies: attaches to the open incident if one is active, otherwise opens a new one. */
    @Transactional
    public Incident registerAnomaly(AnomalyEvent a) {
        Instant cutoff = Instant.now().minus(OPEN_WINDOW);
        Incident inc = incidents
                .findFirstByStatusNotAndLastAnomalyAtAfterOrderByLastAnomalyAtDesc(IncidentStatus.RESOLVED, cutoff)
                .orElse(null);
        if (inc == null) {
            inc = new Incident();
            inc.title = "Anomaly on " + a.service() + " (" + a.metric() + ")";
            created.increment();
            log.warn("Opened incident {} for {} {}", inc.id, a.service(), a.metric());
        }
        List<AnomalyEvent> list = new ArrayList<>(anomalies(inc));
        if (list.size() < 200) list.add(a);
        inc.anomaliesJson = Json.toJson(list);

        LinkedHashSet<String> services = new LinkedHashSet<>(inc.services());
        services.add(a.service());
        inc.affectedServices = String.join(",", services);
        if (a.severity().ordinal() > inc.severity.ordinal()) inc.severity = a.severity();
        inc.lastAnomalyAt = Instant.now();
        return incidents.save(inc);
    }

    public List<AnomalyEvent> anomalies(Incident inc) {
        return Json.fromJson(inc.anomaliesJson, ANOMALIES);
    }

    public Incident get(UUID id) {
        return incidents.findById(id).orElseThrow(() -> new NoSuchElementException("Incident not found: " + id));
    }

    @Transactional
    public Incident resolve(UUID id, String by) {
        Incident inc = get(id);
        if (inc.status == IncidentStatus.RESOLVED) return inc;
        inc.status = IncidentStatus.RESOLVED;
        inc.resolvedAt = Instant.now();
        inc.report = reports.generate(inc, by);
        incidents.save(inc);
        knowledge.indexIncident(inc);
        log.info("Incident {} resolved by {}", id, by);
        return inc;
    }
}

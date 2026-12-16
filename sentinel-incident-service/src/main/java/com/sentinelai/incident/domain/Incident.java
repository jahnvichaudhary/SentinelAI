package com.sentinelai.incident.domain;

import com.sentinelai.common.Severity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Incident aggregate. Public fields keep the entity compact; JPA uses field access. */
@Entity
@Table(name = "incidents")
public class Incident {
    @Id public UUID id = UUID.randomUUID();
    public String title;
    @Enumerated(EnumType.STRING) public IncidentStatus status = IncidentStatus.DETECTED;
    @Enumerated(EnumType.STRING) public Severity severity = Severity.LOW;
    public Instant createdAt = Instant.now();
    public Instant lastAnomalyAt = Instant.now();
    public Instant analyzedAt;
    public Instant resolvedAt;
    @Column(columnDefinition = "text") public String affectedServices = "";
    @Column(columnDefinition = "text") public String anomaliesJson = "[]";
    @Column(columnDefinition = "text") public String logAnalysis;
    public String rootCauseService;
    @Column(columnDefinition = "text") public String rootCause;
    public Double confidence;
    @Column(columnDefinition = "text") public String evidence;
    @Column(columnDefinition = "text") public String report;

    @OneToMany(mappedBy = "incident", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    public List<RemediationAction> remediations = new ArrayList<>();

    /** Affected services as a list (not a bean getter, so it is not serialized). */
    public List<String> services() {
        return affectedServices == null || affectedServices.isBlank()
                ? List.of() : List.of(affectedServices.split(","));
    }
}

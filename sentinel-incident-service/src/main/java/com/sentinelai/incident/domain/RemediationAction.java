package com.sentinelai.incident.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sentinelai.common.ActionType;
import com.sentinelai.common.RiskLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A remediation proposed by the AI. It only runs after a human approves it. */
@Entity
@Table(name = "remediation_actions")
public class RemediationAction {
    @Id public UUID id = UUID.randomUUID();

    @JsonIgnore
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "incident_id")
    public Incident incident;

    @Enumerated(EnumType.STRING) public ActionType type;
    public String targetService;
    @Column(columnDefinition = "text") public String description;
    @Column(columnDefinition = "text") public String rationale;
    @Enumerated(EnumType.STRING) public RiskLevel risk;
    @Enumerated(EnumType.STRING) public RemediationStatus status = RemediationStatus.PENDING_APPROVAL;
    public String approvedBy;
    @Column(columnDefinition = "text") public String approvalComment;
    public Instant decidedAt;
    public Instant executedAt;
    @Column(columnDefinition = "text") public String executionResult;

    @JsonProperty("incidentId")
    public UUID incidentId() {
        return incident == null ? null : incident.id;
    }
}

package com.sentinelai.incident.ingest;

import com.sentinelai.common.AnomalyEvent;
import com.sentinelai.common.Json;
import com.sentinelai.common.LogEvent;
import com.sentinelai.common.Topics;
import com.sentinelai.incident.service.IncidentManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class KafkaIngestListener {
    private static final Logger log = LoggerFactory.getLogger(KafkaIngestListener.class);

    private final RecentLogStore logs;
    private final IncidentManager incidents;

    public KafkaIngestListener(RecentLogStore logs, IncidentManager incidents) {
        this.logs = logs;
        this.incidents = incidents;
    }

    @KafkaListener(topics = Topics.LOGS, groupId = "sentinel-incident-logs")
    public void onLog(String payload) {
        try {
            logs.add(Json.fromJson(payload, LogEvent.class));
        } catch (RuntimeException e) {
            log.warn("Dropping log event: {}", e.getMessage());
        }
    }

    @KafkaListener(topics = Topics.ANOMALIES, groupId = "sentinel-incident-anomalies")
    public void onAnomaly(String payload) {
        try {
            incidents.registerAnomaly(Json.fromJson(payload, AnomalyEvent.class));
        } catch (RuntimeException e) {
            log.error("Failed to register anomaly", e);
        }
    }
}

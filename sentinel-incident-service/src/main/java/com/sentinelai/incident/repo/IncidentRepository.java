package com.sentinelai.incident.repo;

import com.sentinelai.incident.domain.Incident;
import com.sentinelai.incident.domain.IncidentStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {
    List<Incident> findByStatusAndLastAnomalyAtBefore(IncidentStatus status, Instant before);

    Optional<Incident> findFirstByStatusNotAndLastAnomalyAtAfterOrderByLastAnomalyAtDesc(IncidentStatus status, Instant after);

    long countByStatusNot(IncidentStatus status);

    List<Incident> findAllByOrderByCreatedAtDesc();
}

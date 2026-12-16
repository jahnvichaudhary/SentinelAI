package com.sentinelai.incident.repo;

import com.sentinelai.incident.domain.RemediationAction;
import com.sentinelai.incident.domain.RemediationStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RemediationActionRepository extends JpaRepository<RemediationAction, UUID> {
    List<RemediationAction> findByStatus(RemediationStatus status);
}

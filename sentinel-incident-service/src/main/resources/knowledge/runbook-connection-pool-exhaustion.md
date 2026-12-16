# Runbook: Connection pool exhaustion
Symptoms: "HikariPool-1 - Connection is not available, request timed out after 30000ms", error_rate and latency spike, active=max, waiting grows.
Cause: leaked connections, slow queries holding connections, or traffic above pool capacity.
Mitigation: restart the leaking service to release connections (medium risk), scale up database/pool limits (low risk), fail over the database if connections cannot be freed (high risk).
Prevention: connection leak detection, tuned pool size, circuit breakers on callers.

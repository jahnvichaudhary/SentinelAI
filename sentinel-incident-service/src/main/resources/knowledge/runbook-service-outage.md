# Runbook: Service crash / outage (error rate near 100%)
Symptoms: error_rate approx 1.0, latency at timeout, "connection refused", health check failed; the api-gateway shows upstream 503 errors.
Mitigation: restart the service (medium risk). If it crashes again after restart, roll back the most recent deployment (high risk). Enable a circuit breaker on the gateway to protect healthy services.
Verification: error_rate returns to baseline for 5 minutes before closing the incident.

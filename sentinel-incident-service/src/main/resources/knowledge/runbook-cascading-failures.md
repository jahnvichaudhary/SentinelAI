# Runbook: Cascading failures
Symptoms: many services alert at the same time, api-gateway shows upstream timeouts and 503s.
Method: find the deepest failing dependency in the topology; failures propagate upward to dependants, so fix the origin first. Resource faults (memory, CPU) do not propagate and must be fixed on the service that shows them. Several origins can exist at once.
Mitigation: enable circuit breakers on callers to shed load, then remediate each origin separately.

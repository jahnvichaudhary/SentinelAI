# Runbook: JVM memory leak / OutOfMemoryError
Symptoms: memory_percent climbs steadily, "GC overhead: Full GC", "java.lang.OutOfMemoryError: Java heap space", latency rises as GC pauses grow.
Mitigation: rolling restart of the service reclaims the heap (medium risk, resolves immediately). If the leak began with a recent release, roll back the deployment (high risk).
Diagnosis: take a heap dump before restarting when possible; look at unbounded caches.
Prevention: bounded caches, heap alerts at 75%, canary deploys.

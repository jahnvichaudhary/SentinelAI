# Runbook: CPU saturation
Symptoms: cpu_percent above 95%, "Thread pool exhausted: queue size reached, rejecting task", latency up 3-5x.
Mitigation: add replicas / scale up (low risk, preferred). Restart only if threads are stuck.
Prevention: autoscaling on CPU, load shedding, profiling hot paths.

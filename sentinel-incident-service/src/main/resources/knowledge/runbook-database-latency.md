# Runbook: Database slow queries and high latency (postgres-db)
Symptoms: latency_ms on postgres-db rises 5-10x, "Slow query detected", lock waits, dependants (order, inventory, payment) time out.
Diagnosis: check pg_stat_activity for long-running queries and blocking locks; check CPU on the primary.
Mitigation: 1) scale up database capacity or add read replicas (low risk). 2) terminate blocking sessions. 3) fail over to the standby replica if the primary stays degraded (high risk, brief write interruption).
Prevention: add missing indexes, set statement_timeout, review recent migrations.

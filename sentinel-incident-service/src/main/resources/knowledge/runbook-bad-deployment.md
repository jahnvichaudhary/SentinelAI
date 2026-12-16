# Runbook: Faulty deployment (elevated errors without resource pressure)
Symptoms: error_rate rises right after a release, stack traces such as NullPointerException in new code, CPU and memory normal.
Mitigation: roll back to the previous release (medium risk, fastest fix). A restart rarely helps because the bug is in the code.
Prevention: canary releases with automatic rollback on error budget burn.

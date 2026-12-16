# Past incident INC-2026-02: order-service OutOfMemoryError
order-service memory climbed to 95% over 40 minutes after release 4.2 introduced an unbounded cache. Restart restored service immediately; rollback of release 4.2 prevented recurrence.
Lesson: restart is a safe short-term fix, rollback is the permanent fix.

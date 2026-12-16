# Past incident INC-2025-11: order table lock contention
postgres-db latency rose 9x after a batch job locked the orders table. order-service and api-gateway timed out.
Resolution: scaling up the database and terminating the batch job restored service in 12 minutes. Follow-up: batch job moved to off-peak window.

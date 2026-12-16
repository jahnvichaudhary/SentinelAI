# SentinelAI – Autonomous AI Production Incident Management System

SentinelAI watches a fleet of microservices in real time, detects anomalies in the metric stream, investigates them with an LLM
(log analysis, root-cause identification, RAG over runbooks and past incidents), proposes recovery actions,
writes the incident report – and **never changes production until a human approves the action**.

## Technology (only these are used)

| Concern | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.4 |
| AI integration | Spring AI 1.0 (`ChatClient`, `VectorStore`) |
| AI models | OpenAI API or any OpenAI-compatible LLM (`OPENAI_BASE_URL`) |
| Event processing | Apache Kafka |
| Database | PostgreSQL |
| Vector search | pgvector (HNSW, cosine) |
| Caching | Redis |
| Monitoring | Prometheus, Grafana |
| Distributed tracing | OpenTelemetry (Micrometer Tracing → OTLP → collector) |
| Deployment | Docker, Kubernetes |

## Architecture

```mermaid
flowchart LR
  SIM[sentinel-simulator<br/>multi-service failure simulation] -- sentinel.metrics / sentinel.logs --> K[(Kafka)]
  K -- metrics --> DET[sentinel-detector<br/>EWMA z-score anomaly detection]
  DET -- cooldown + baselines --> R[(Redis)]
  DET -- sentinel.anomalies --> K
  K -- logs --> INC
  K -- anomalies --> INC[sentinel-incident-service]
  INC -- recent logs --> R
  INC <-- incidents, actions --> PG[(PostgreSQL + pgvector)]
  INC -- chat / embeddings --> LLM[OpenAI-compatible LLM]
  OP([On-call engineer]) -- approve / reject --> INC
  INC -- approved action --> SIM
  SIM & DET & INC -- /actuator/prometheus --> P[Prometheus] --> G[Grafana]
  SIM & DET & INC -- OTLP traces --> OT[OpenTelemetry Collector]
```

### Modules

| Module | Responsibility |
|---|---|
| `sentinel-common` | Shared events (`MetricEvent`, `LogEvent`, `AnomalyEvent`), Kafka topics, service topology, JSON helper |
| `sentinel-simulator` | Simulates 5 dependent services (gateway, order, payment, inventory, postgres). Injects faults, propagates failures through the dependency graph, publishes metrics + logs, and applies remediation actions |
| `sentinel-detector` | Real-time anomaly detection (EWMA mean/variance + z-score, consecutive-breach rule, Redis cooldown + cached baselines) |
| `sentinel-incident-service` | Incident correlation, AI analysis pipeline, RAG, recommendations, reports, human approval API, closed-loop auto-resolve |

### Feature map

| Feature | Where |
|---|---|
| Real-time anomaly detection | `sentinel-detector` → `EwmaDetector`, `DetectionService` |
| AI-powered log analysis | `LogAnalysisService` (structured output via Spring AI) |
| Root-cause identification | `RootCauseService` + `ServiceTopology.originCandidates` + anomalies + logs + RAG |
| RAG-based incident investigation | `KnowledgeBase` (pgvector) + `InvestigationService` (`POST /api/incidents/{id}/investigate`) |
| Intelligent recovery recommendations | `RecoveryRecommendationService` (risk-ranked proposals) |
| Automated incident reports | `ReportService` (Markdown post-mortem, `GET /api/incidents/{id}/report`) |
| Human-approved remediation | `RemediationService`: actions stay `PENDING_APPROVAL` until a named approver calls `approve` |
| Multi-service failure simulation | `Scenario.CASCADING_FAILURE` and 6 other scenarios in `sentinel-simulator` |

Incident lifecycle: `DETECTED → ANALYZING → AWAITING_APPROVAL → REMEDIATING → RESOLVED`.
After an approved action runs, the incident is auto-resolved once no anomalies appear for 90 s, and the resolved incident is
embedded into pgvector so future investigations can learn from it.

**No LLM key?** Every AI step has a deterministic fallback (log clustering, topology + metric heuristics, rule-based
recommendations), so the whole demo works offline. Set `SENTINEL_AI_ENABLED=false` to force this mode.

## Quick start (Docker Compose)

Requirements: Docker with Compose v2 (the images build the Maven modules inside Docker; no local JDK needed).

```bash
cp .env.example .env            # put your OPENAI_API_KEY (or compatible endpoint) here
docker compose --env-file .env up --build -d
```

| URL | What |
|---|---|
| http://localhost:8080/api/incidents | Incident API |
| http://localhost:8081/api/simulate/state | Simulator state |
| http://localhost:3000 | Grafana (dashboard **SentinelAI Overview**) |
| http://localhost:9090 | Prometheus |

### Demo (about 2 minutes)

```bash
./scripts/demo.sh CASCADING_FAILURE      # or any scenario below
```

Or manually:

```bash
# 1. wait ~40 s so the detector learns baselines, then inject a multi-service failure
curl -X POST localhost:8081/api/simulate/scenarios/CASCADING_FAILURE

# 2. after ~1 min the incident is analysed and waits for approval
curl localhost:8080/api/incidents
curl localhost:8080/api/remediations/pending

# 3. ask the RAG investigator
curl -X POST localhost:8080/api/incidents/<ID>/investigate -H 'Content-Type: application/json' \
     -d '{"question":"Have we seen this before and what fixed it?"}'

# 4. a human approves (or rejects) each action
curl -X POST localhost:8080/api/remediations/<ACTION_ID>/approve -H 'Content-Type: application/json' \
     -d '{"approvedBy":"jane.doe","comment":"ok to restart"}'

# 5. read the generated report (also produced when the incident auto-resolves)
curl localhost:8080/api/incidents/<ID>/report
```

Scenarios (`GET /api/simulate/scenarios`): `DB_SLOWDOWN`, `DB_CONNECTION_EXHAUSTION`, `PAYMENT_OUTAGE`, `BAD_DEPLOYMENT`,
`ORDER_MEMORY_LEAK`, `INVENTORY_CPU_SATURATION`, `CASCADING_FAILURE`. Reset with `POST /api/simulate/reset`.
Approving an action that does not address the fault shows `NO EFFECT` – the human stays in the loop.

### REST API (incident service)

| Method & path | Purpose |
|---|---|
| `GET /api/incidents`, `GET /api/incidents/{id}` | List / detail |
| `GET /api/incidents/{id}/report` | Markdown incident report |
| `POST /api/incidents/{id}/analyze` | Re-run the AI analysis |
| `POST /api/incidents/{id}/investigate` | RAG Q&A `{ "question": "..." }` |
| `POST /api/incidents/{id}/resolve` | Close incident (regenerates report, indexes it into pgvector) |
| `GET /api/remediations/pending` | Actions awaiting approval |
| `POST /api/remediations/{id}/approve` / `reject` | `{ "approvedBy": "name", "comment": "..." }` (approver name mandatory) |

## Local development (without Docker for the apps)

```bash
docker compose up -d postgres redis kafka        # infrastructure only (Kafka is also on localhost:29092 for host apps)
export KAFKA_BOOTSTRAP=localhost:29092
mvn -q clean verify                              # JDK 21 + Maven 3.9+
mvn -pl sentinel-simulator spring-boot:run &
mvn -pl sentinel-detector spring-boot:run &
mvn -pl sentinel-incident-service spring-boot:run
```

## Kubernetes

```bash
for m in simulator detector incident-service; do
  docker build --build-arg MODULE=sentinel-$m -t sentinelai/sentinel-$m:1.0.0 .
done
# kind:     kind load docker-image sentinelai/sentinel-simulator:1.0.0 ... (repeat for each image)
# minikube: minikube image load sentinelai/sentinel-simulator:1.0.0 ... (repeat)
# edit k8s/00-namespace-config.yaml: set OPENAI_API_KEY and passwords
kubectl apply -f k8s/
kubectl -n sentinelai port-forward svc/sentinel-incident-service 8080:8080
kubectl -n sentinelai port-forward svc/sentinel-simulator 8081:8081
kubectl -n sentinelai port-forward svc/grafana 3000:3000
```
The Kubernetes Grafana is provisioned with the Prometheus datasource only; import `deploy/grafana/dashboards/sentinelai.json`
via *Dashboards → Import*. Kafka/Postgres/Redis manifests are single-node demo setups; use managed or operator-based
services in production.

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `OPENAI_API_KEY` | `missing-key` | LLM key (fallback heuristics are used if calls fail) |
| `OPENAI_BASE_URL` | `https://api.openai.com` | Any OpenAI-compatible endpoint |
| `LLM_MODEL` / `EMBEDDING_MODEL` | `gpt-4o-mini` / `text-embedding-3-small` | Models. The pgvector schema uses 1536 dimensions; if your embedding model differs, change `spring.ai.vectorstore.pgvector.dimensions` and recreate the `vector_store` table |
| `SENTINEL_AI_ENABLED` | `true` | `false` = heuristics only |
| `sentinel.detector.*` | see `application.yml` | z-threshold, warm-up, consecutive breaches, EWMA alpha, cooldown |
| `sentinel.incident.*` | 15 s / 90 s | Debounce before analysis / quiet time before auto-resolve |

## Observability

* **Prometheus metrics:** `sentinel_sim_*` (simulated service health), `sentinel_anomalies_detected_total`,
  `sentinel_incidents_created_total`, `sentinel_incidents_open`, `sentinel_remediations_approved_total`,
  `sentinel_incident_analysis_seconds`.
* **Tracing:** every service exports OTLP traces; Kafka producer/consumer observations propagate context across services.
  The bundled collector prints spans (`debug` exporter); point it to any OTLP backend.

## Project layout

```
sentinelai/
├── pom.xml                       parent POM (Spring Boot 3.4.5, Spring AI BOM)
├── sentinel-common/              shared events, topology
├── sentinel-simulator/           failure simulation + remediation target
├── sentinel-detector/            streaming anomaly detection
├── sentinel-incident-service/    AI investigation, RAG, approvals, reports
│   └── src/main/resources/knowledge/   runbooks + past incidents (RAG corpus)
├── deploy/                       Prometheus, Grafana, OTel collector configs
├── k8s/                          Kubernetes manifests
├── scripts/demo.sh               end-to-end demo
├── Dockerfile                    multi-stage build, one image per module (--build-arg MODULE=...)
└── docker-compose.yml
```

## Notes and limitations

* The source was written to compile against Spring Boot 3.4.5 / Spring AI 1.0.0 but could not be built in the authoring sandbox
  (no access to Maven Central). Run `mvn clean verify` first; if a dependency version drifts, adjust the two version properties in the root `pom.xml`.
* Remediation targets the bundled simulator through its REST API. To use it on real infrastructure, replace
  `RemediationService.execute` with calls to your orchestrator (Kubernetes API, Argo, Ansible, ...), keeping the approval gate.
* There is no authentication on the APIs; add Spring Security/OIDC before exposing them, and bind `approvedBy` to the authenticated user.
* Entities use public fields for brevity; swap in accessors if your style guide requires them.

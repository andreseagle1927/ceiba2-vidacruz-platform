# VidaCruz backend specification

Source of requirements — `enunciado-prueba-dev-webflux.pdf`, pages 1–8. RF and RN identifiers refer to the assignment. Field spellings beyond the supplied examples, HTTP success codes, storage design, time conventions and operational policies below are proposed implementation decisions. Decisions are documented in [ADR-0001](docs/adr/0001-service-boundaries-and-storage.md), [ADR-0002](docs/adr/0002-grounded-protocol-assistant.md), and [ADR-0003](docs/adr/0003-escalation-alert-delivery.md); acceptance evidence is in [test-validations.md](test-validations.md).

## Scope and boundaries

Two independently deployable reactive services serve all 12 rooms. Assume a patient ID identifies one emergency visit. Counts and reports are group-wide because the input has no facility identifier. No frontend, patient identity matching or clinical advice outside the supplied corpus.

| Boundary | Responsibility | Example |
| --- | --- | --- |
| domain | Immutable values, invariants and decisions with explicit time inputs | Visit, VitalSigns, TriagePolicy, Transition, Evidence |
| application | One use case per business action, transaction scope and narrow ports | RegisterVisit, EscalateOverdue, QueryProtocol, VisitStore, EvidenceSearch |
| adapters/in | Decode, authenticate, invoke a use case, map errors or offsets | WebFlux, scheduler, Kafka listener |
| adapters/out | Implement ports and map external records | R2DBC, Kafka sender, Redis, Spring AI, WebClient |
| bootstrap | Wire constructor dependencies and validate configuration | Spring configuration |

Dependencies point inward. Domain imports only JDK types. Application may use Mono and Flux but knows no Spring, SQL, Kafka or provider DTOs. Use an application transaction port implemented with TransactionalOperator. Avoid a shared patient entity across services. Share versioned JSON fixtures for compatibility tests.

Apply SOLID through small cohesive handlers, a single ordered classification policy, separate read and write ports and substitutable adapters tested against the same contracts. Inject Clock and configuration. Keep domain names consistent, reject invalid values at construction, avoid mutable DTOs crossing boundaries and add abstractions only for meaningful variation. Map typed failures once at each inbound boundary.

## HTTP conventions

All business endpoints require `X-API-Key`. Return 401 for absent or invalid credentials, 400 for malformed input, 404 for unknown visits, 409 for conflicting transitions and 503 for unavailable dependencies. Use JSON and UTC ISO 8601 timestamps. Return errors such as

```json
{"codigo":"CAMPO_INVALIDO","campo":"presionDiastolica","mensaje":"Debe ser menor que la presión sistólica","correlationId":"req-42"}
```

Accept a bounded, validated correlation ID or generate one. Use UUIDs for visits and events. Reject missing and null required fields. Never echo medical data in errors.

## RF-01 · Registration and RN-01 classification

`POST /triage/pacientes` accepts the [README example](README.md). Require trimmed nonblank text and integer numeric fields except decimal temperature. Ranges include both endpoints.

| Field | Constraint |
| --- | --- |
| nombreCompleto | 3–100 Unicode code points after trimming |
| edad | 0–120 years |
| frecuenciaCardiaca | 20–250 bpm |
| presionSistolica | 60–260 mmHg |
| presionDiastolica | 30–160 mmHg and strictly below systolic |
| spo2 | 70–100 percent |
| temperatura | 34.0–42.0 °C |
| dolor | 0–10 |
| gcs | 3–15 |
| quejaPrincipal | Nonblank text |

Apply the first matching severity in rows 1–3. For the remaining visits refine the level 4 default with the administrative exception. This makes E5 reachable.

| Level | Any matching condition | RN-02 minutes |
| --- | --- | ---: |
| 1 CRITICO | HR < 40 or > 120, SpO₂ < 90, systolic < 90, GCS ≤ 8 | 5 |
| 2 URGENTE | SpO₂ 90–93, systolic 90–100, temperature ≥ 38.5, GCS 9–13 | 10 |
| 3 URGENTE_2 | HR 90–120, 38.0 ≤ temperature < 38.5, pain ≥ 7 | 30 |
| 4 NO_URGENTE | Remaining nonadministrative visits | 60 |
| 5 NO_URGENTE_2 | Remaining administrative visits | 120 |

Match the entire complaint after Unicode NFC normalization, trimming, collapsing whitespace and lowercasing. Preserve accents. Allowed phrases are `documentos`, `recolección de resultados`, `renovación de recetario`, `vacunación` and `seguimiento`.

Persist the configured SLA and deadline at registration. Return 201 after commit and enqueue `paciente_registrado` within that transaction.

```json
{"id":"8a5d98ab-a8ca-40b8-9db8-73ff07047801","nivel":"CRITICO","slaMinutos":5,"estado":"REGISTRADO","fechaRegistro":"2026-10-29T14:00:00Z"}
```

## RF-02 · Visit lifecycle

`PATCH /triage/pacientes/{id}/estado` accepts `{"estado":"EN_CONSULTA"}` or another known state. Return 200 with the updated visit. Unknown enum values are 400. Known transitions outside this table, including repeats, are 409 with a descriptive message.

| From | To | Event |
| --- | --- | --- |
| REGISTRADO | EN_CONSULTA | paciente_en_consulta |
| REGISTRADO | ALTA | paciente_alta |
| EN_CONSULTA | ALTA | paciente_alta |

`GET /triage/pacientes/{id}` returns 200 with all submitted fields, registration response fields, current estado, escalado, fechaEstado, nullable primeraConsulta and tiempoEnEstadoSegundos (whole elapsed seconds since fechaEstado). Set primeraConsulta once on consultation. Preserve it on discharge.

## RF-03 · Deadlines, concurrency and audit

Expose `triage.sla-minutos.<level>` and `triage.scan-interval` (proposed 10s) as positive configuration. Changes apply to new visits. A periodic worker scans bounded batches ordered by deadline and ID using a partial index on unflagged registered visits. Skip locked rows and drain due batches without overlapping local scans.

**RN-03.** Within one PostgreSQL transaction use a conditional update and RETURNING. Require `estado='REGISTRADO' AND NOT escalado AND deadline < :now`. Equality is still within SLA. Only a winning update increments the version, sets escalado and writes audit and `paciente_escalado`. Preserve level, state and fechaEstado. The flag survives consultation and discharge. Serialize PATCH against the same row and validate the latest state under lock.

**RN-04.** For every successful mutation atomically persist visit, append-only audit and outbox. Audit stores event ID, timestamp, visit ID, previous and new states, event type, flag before/after and version. Registration has null previous state. Escalation has identical states. Enforce unique (visit ID, version) and one escalation audit per visit. Grant audit insert/read only to the application. No delete API.

## Integration and RF-06 alerts

Publish JSON on `triaje.eventos`, key = pacienteId, version starting at 1. Each message is a post-change snapshot with no name, complaint or vital signs.

```json
{"schemaVersion":1,"eventId":"9775fa0d-9cec-4537-a430-522cc63dc480","pacienteId":"8a5d98ab-a8ca-40b8-9db8-73ff07047801","version":2,"tipo":"paciente_escalado","nivel":"CRITICO","estado":"REGISTRADO","escalado":true,"ocurridoEn":"2026-10-29T14:05:01Z","correlationId":"req-42"}
```

Relay the oldest unpublished version per visit using bounded claims with expiring leases. Mark sent after Kafka acknowledgement. Retry transient failures with capped exponential backoff and jitter. A crash after acknowledgement can redeliver the same event ID. RN-03 guarantees one logical event. Monitor backlog age and retain events across the rebuild window.

A separate Triage consumer group filters escalations. POST the snapshot to the configured team receiver with webhook authentication and `Idempotency-Key` equal to eventId. The receiver must persist deduplication keys. Commit offsets after 2xx or confirmed transfer to a restricted dead-letter topic. Retry timeouts, 429 and 5xx three times with backoff, quarantine permanent errors immediately. Alert operators on quarantine, fix the cause and replay with the original ID. See ADR-03 for assumptions.

## RF-04B · Active visits

`GET /asistente/estado-urgencias` returns 200 with all five keys, including zeros.

```json
{"CRITICO":1,"URGENTE":0,"URGENTE_2":0,"NO_URGENTE":0,"NO_URGENTE_2":0}
```

An independent group consumes Kafka without calling Triage. In one Redis script ignore older or equal versions, subtract the previous active contribution, add the new one unless ALTA and save the latest version and state. Keep discharge markers against stale replay. Commit offsets only after durable processing. Quarantine malformed events with diagnostics and flag incomplete data. Return 503 during an incomplete rebuild or Redis outage. Rebuild an empty namespace from earliest retained full history with a new group, catch up to recorded offsets and switch readers atomically. If history is incomplete, restore a compatible snapshot plus offsets first. Track consumer lag.

## RF-04A · Protocol retrieval and RN-05

`POST /asistente/consulta` requires a nonblank `pregunta`. Ship the following seven sections verbatim from page 6 as versioned UTF-8 resources. Preserve the title, heading, punctuation and numerical qualifiers. Use each heading as seccion.

| ID | Title | Sections |
| --- | --- | --- |
| PROTO-001 | Crisis Hipertensiva, manejo inicial | Definición, Medidas iniciales, Contraindicaciones |
| PROTO-002 | Sepsis, identificación temprana (qSOFA) | Criterios, Acciones iniciales |
| PROTO-003 | Deshidratación pediátrica | Clasificación, Rehidratación |

1. Embed title, heading and section together. Retrieve up to three candidates above a configurable minimum cosine similarity. Calibrate on Spanish positives and unrelated negatives. Require topic and intent agreement using a reviewed vocabulary alongside similarity. Abstain on ambiguous or unsupported requests.
2. With no relevant evidence return 200 with exactly `{"respuesta":"No existe protocolo disponible","fuentes":[]}`. Skip generation.
3. Send only the question and eligible sections to the configured provider. Treat the question as untrusted input. Require structured selection of one or more candidate IDs. Reject unknown, irrelevant, empty or malformed selections. Never pass through generated prose.
4. Resolve every selection against the same corpus version. Return 200 with exact section text in selection order and distinct matching sources. Example for a question about sepsis criteria from the exercise corpus

```json
{"respuesta":"2 o más de: frecuencia respiratoria ≥ 22, alteración del estado mental, presión sistólica ≤ 100 mmHg.","fuentes":[{"protocolo":"PROTO-002","seccion":"Criterios"}]}
```

5. Apply a configurable timeout inside the reactive Resilience4j breaker. Timeout, provider outage or open circuit returns 503 with `ASISTENTE_NO_DISPONIBLE` and a clear Spanish message. Invalid model output returns 503 with `RESPUESTA_NO_VERIFICABLE`. Neither response includes clinical text. Keep counts and Triage available. Exact extraction guarantees text provenance, while relevance still requires evaluation.

## RF-05 · Hourly operation report

`GET /triage/reportes/operacion?desde=2026-10-29T14:00:00Z&hasta=2026-10-29T15:00:00Z` accepts offset-aware ISO 8601 timestamps. Require desde < hasta. Group by UTC registration hour in [desde, hasta). Include all registrations in totals. Compute wait only for visits with a first consultation, including later discharges and consultations after the requested window as known at query time. Omit empty hours, return [] for no records and null statistics without samples. Return 200 with an ascending array of hora, total, porNivel (five keys), esperaPromedioMinutos and p95Minutos. Round only final statistics to two decimals.

Proposed parameterized PostgreSQL query, with timestamptz columns and a registration index. Map one row per hour over R2DBC. No in-memory aggregation.

```sql
WITH cohort AS (
  SELECT date_trunc('hour', registered_at, 'UTC') AS hora, nivel,
         extract(epoch FROM first_consult_at - registered_at) / 60.0 AS wait_min
  FROM visit
  WHERE registered_at >= :desde AND registered_at < :hasta
)
SELECT hora, count(*) AS total,
       count(*) FILTER (WHERE nivel = 'CRITICO') AS critico,
       count(*) FILTER (WHERE nivel = 'URGENTE') AS urgente,
       count(*) FILTER (WHERE nivel = 'URGENTE_2') AS urgente_2,
       count(*) FILTER (WHERE nivel = 'NO_URGENTE') AS no_urgente,
       count(*) FILTER (WHERE nivel = 'NO_URGENTE_2') AS no_urgente_2,
       round(avg(wait_min), 2) AS avg_min,
       round((percentile_cont(0.95) WITHIN GROUP
             (ORDER BY wait_min))::numeric, 2) AS p95_min
FROM cohort GROUP BY hora ORDER BY hora;
```

## Runtime requirements

- Compose publishers end to end. No block(), join(), nested subscribe(), JDBC or filesystem work on request threads. Use asynchronous Kafka sends, sequential processing per partition, bounded concurrency across partitions and bounded queues. Isolate synchronous embedding work on a dedicated bounded scheduler. Load resources at startup.
- Use environment secrets and AKS Secret references. Limit request sizes, use bound SQL parameters and redact prompts, keys, names and vitals from structured logs. Propagate correlationId through Reactor context, Kafka and alerts.
- Expose internal Actuator liveness and readiness probes. Liveness checks process health. Triage readiness depends on PostgreSQL and schema. Assistant readiness requires the loaded index and usable Redis projection. Broker disruption surfaces as lag and backlog. LLM failure degrades only queries.
- Micrometer counters for committed classifications by level and escalations, timer for LLM calls by outcome, breaker state, dead letters, consumer lag and oldest pending outbox age. Avoid visit IDs as metric tags. OpenTelemetry tracing is optional.

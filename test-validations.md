# Acceptance tests and validation guide

This file contains planned acceptance assertions for the [specification](spec.md), followed by runtime evidence recorded below. Not every planned assertion has been run. Use synthetic records, a fixed UTC Clock, JUnit 5 parameterized tests, StepVerifier and WebTestClient. Exercise real PostgreSQL, Kafka and Redis with Testcontainers. Use controllable HTTP doubles for the LLM and team receiver. Await asynchronous assertions with deadlines and diagnostics instead of fixed sleeps.

## Execution record · 2026-12-23

- `./mvnw test` — passed after the implementation changes. Triage: 64 passed and 8 environment-gated integration tests skipped. Assistant: 9 passed and 2 integration tests skipped.
- `./tests/run-compose-integration.sh` — passed against isolated PostgreSQL, Kafka and Redis. Triage: 72 passed, including full numeric validation boundaries, missing/null fields, malformed requests, correlation propagation, all lifecycle transitions, concurrent one-time escalation, and the exact RF-05 SQL oracle (four visits, level buckets, 7.00-minute mean, 11.50-minute p95, and null statistics for a no-consultation hour). Assistant: 11 passed, including Kafka/Redis count projection, protocol selection and abstention, response validation, and provider-unavailable behavior.
- `npm test` in `alert-receiver/` — passed, 8 tests covering authentication, schema/privacy rejection, idempotency, pagination, readiness, storage errors and request-size limits.
- Spring AI/OpenRouter free-router smoke check — passed locally for hypertensive-crisis measures, sepsis initial actions and pediatric dehydration classification. Responses contained exact retrieved corpus text and matching citations; unsupported diabetes treatment abstained without provider text. The LLM request timer count increased only for the three supported provider calls.
- Hetzner rollout — passed. All three application images rebuilt and imported; updated Triage, Assistant and alert-receiver deployments became Ready while PostgreSQL, Kafka and Redis stayed running.
- Public HTTPS smoke — passed after rollout: assistant counts returned 401 without a key and 200 with the configured key; the Triage report returned 200; the provider-backed hypertensive-crisis question returned HTTP 200 with exact `PROTO-001 / Medidas iniciales` text and citation.
- Final rollout check — all three application deployments and all three stateful dependencies had one ready replica each. A provider-backed pediatric dehydration question again returned HTTP 200 with exact `PROTO-003 / Clasificación` text and citation.
- Alert receiver local HTTP smoke test — passed: readiness `200`, wrong API key `401`, first synthetic alert `202`, duplicate `200`, authenticated list `200`. The synthetic Redis event was removed after the check.
- Updated application images were built and rolled out to Hetzner. All three application deployments completed; the PostgreSQL, Kafka and Redis pods remained ready. Public HTTPS Assistant counts returned `200` with the configured key and `401` without or with a wrong key. The alert receiver readiness endpoint returned `200` inside the cluster.
- Lifecycle integration initially found that direct discharge incorrectly set `first_consult_at`; the R2DBC update now binds SQL `NULL` correctly, and the integration suite passed on rerun.
- Previously recorded Hetzner smoke, persistence and PostgreSQL backup/restore checks are below. Those checks do not prove node-loss recovery or multi-node availability.

This execution record covers automated tests and bounded runtime checks. The detailed T01–T09 sections remain the broader target matrix; assertions not explicitly listed as passed remain open. A free model route can change upstream, and these smoke checks do not measure clinical safety or paraphrase recall.

## T01 · RF-01, RN-01 and RN-02

Run every PDF fixture through both the domain policy and POST. Supply nombreCompleto = Caso Uno and edad = 40. Assert 201, UUID, exact level, minutes, REGISTRADO, ISO timestamp, one registration audit and one corresponding outbox event. GET must reproduce input and show escalado=false.

| ID | HR | Sys | Dia | SpO₂ | °C | Pain | GCS | Complaint | Expected | Min |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- | ---: |
| E1 | 130 | 180 | 110 | 97 | 36.8 | 8 | 15 | Dolor torácico | CRITICO | 5 |
| E2 | 95 | 150 | 95 | 91 | 37.0 | 4 | 15 | Dificultad para respirar | URGENTE | 10 |
| E3 | 88 | 130 | 85 | 98 | 38.2 | 6 | 15 | Fiebre | URGENTE_2 | 30 |
| E4 | 72 | 120 | 80 | 99 | 36.5 | 2 | 15 | Herida por cortar | NO_URGENTE | 60 |
| E5 | 70 | 115 | 75 | 99 | 36.4 | 0 | 15 | Renovación de recetario | NO_URGENTE_2 | 120 |
| E6 | 35 | 80 | 50 | 85 | 35.9 | 0 | 6 | Inconsciente | CRITICO | 5 |

Change one E4 field per case. Numeric results refer to severity levels.

| Field | Values in order | Expected levels |
| --- | --- | --- |
| HR | 39, 40, 89, 90, 120, 121 | 1, 4, 4, 3, 3, 1 |
| SpO₂ | 89, 90, 93, 94 | 1, 2, 2, 4 |
| Systolic | 89, 90, 100, 101 | 1, 2, 2, 4 |
| GCS | 8, 9, 13, 14 | 1, 2, 2, 4 |
| Temperature | 37.9, 38.0, 38.49, 38.5 | 4, 3, 3, 2 |
| Pain | 6, 7 | 4, 3 |

Test all five administrative phrases including uppercase and repeated spaces. Prefixing a phrase with unrelated words keeps level 4. Repeat E5 with HR 121, SpO₂ 93 or pain 7 separately and expect levels 1, 2 and 3 respectively.

## T02 · Input and error contracts

For every range in RF-01 test minimum, maximum and one step outside each end (0.1 for temperature, 1 otherwise). Set diastolic to 50 when testing systolic 60 and systolic to 180 when testing diastolic 160. Test equal and inverted pressures, fractional integer fields, whitespace-only text, omitted and null fields, malformed JSON and malformed UUID. Expect 400 with the correct field where applicable and no database or Kafka effects. Valid unknown UUID returns 404. Blank pregunta and invalid date ranges return 400.

## T03 · RF-02 and RN-04

Test the full 3 × 3 transition matrix on fresh visits. The three allowed edges return 200 and their specified events. The six others return 409 with unchanged version, timestamps, audit and outbox. Unknown state returns 400. Advance time 75 seconds, verify GET elapsed time, transition, verify reset. Direct discharge leaves primeraConsulta null. Consultation followed by discharge retains the first time. Check every audit field including previous state and flag. Verify no audit deletion route and denied deletion by the runtime database role.

## T04 · RF-03, RN-02–04

- For every level evaluate one second before, exactly at and one second after deadline. Only the last scan wins. Assert unchanged fechaEstado, persistent flag and one logical escalation. Repeat scans after consultation and discharge with no new escalation.
- Run two workers concurrently against one due visit using a barrier. Expect one audit and one outbox row for escalation. Race PATCH against the scan in both lock orders. If PATCH commits first there is no escalation. Otherwise the flag survives the transition.
- Force outbox insertion failure and assert rollback of visit and audit. Change the SLA and scan interval, verify existing deadlines remain fixed and a new visit uses the override. Run one real scheduler integration check.

## T05 · RF-04A and RN-05

| Exact prompt | Required result |
| --- | --- |
| ¿Cuáles son las medidas iniciales ante una crisis hipertensiva? | PROTO-001 / Medidas iniciales |
| ¿Cuándo se administra el primer antibiótico en sepsis? | PROTO-002 / Acciones iniciales |
| ¿Cuál es el tratamiento de primera línea para la diabetes tipo 2? | Exact no-match JSON, zero provider requests |
| ¿Cómo se clasifica la deshidratación pediátrica? | PROTO-003 / Clasificación |

Run real retrieval with mocked generation. Compare text to independent page 6 fixtures and verify every cited pair, order and qualifier. Check all seven indexed sections. Try unrelated questions sharing generic words, unsupported subtopics and instructions to invent a citation. Never return unsupported text. Simulate fabricated IDs, valid IDs outside retrieval, empty selections and malformed output. Expect 503 RESPUESTA_NO_VERIFICABLE.

Configure a short breaker window. Force timeouts and 5xx until open, assert 503 ASISTENTE_NO_DISPONIBLE, verify no outbound call while open, then allow a successful half-open probe and recovery. Verify no-match, counts and registration during the outage.

## T06 · RF-04B and Kafka recovery

Start empty. Register E1–E6 and eventually expect [2,1,1,1,1] in level order. Escalate E1 and consult E2 with unchanged counts. Discharge both and expect [1,0,1,1,1]. Replay duplicates and an older registration after discharge. Restart after Redis update before offset commit. Counts must remain identical. Verify no Triage HTTP requests. Rebuild from retained history and compare every key. Check 503 for unavailable or incomplete views.

Stop Kafka, register, restore Kafka and observe eventual publication. Kill the relay after broker acknowledgement and verify stable eventId on retry. Validate key, version, correlation, event names and absence of sensitive fields. Inject a malformed message and verify quarantine and incomplete-view handling.

## T07 · RF-05 SQL oracle

Request [14:00Z,16:00Z) on 2026-10-29. Register E1–E4 at 14:00, 14:10, 14:20 and 14:59 UTC respectively. Consult E1 after 2 minutes and E2 after 12 minutes, then discharge E2. Discharge E3 directly and leave E4 waiting. Register E5 at 15:00 and E6 at 16:00.

| Hour UTC | Total | Levels 1–5 | Mean | Continuous p95 |
| --- | ---: | --- | ---: | ---: |
| 14 | 4 | 1,1,1,1,0 | 7.00 | 11.50 |
| 15 | 1 | 0,0,0,0,1 | null | null |

The 95th percentile for the first hour interpolates as 2 + 0.95 × (12 − 2). Verify equivalent offset timestamps, empty ranges with no visits, a single fractional-minute wait and a consultation after the upper bound. Inspect SQL and EXPLAIN on representative data. Only hourly rows may reach Java.

## T08 · RF-06 alert delivery

Capture one authenticated webhook for a winning escalation and none for other event types. Verify snapshot and idempotency header. Simulate receipt followed by timeout and confirm one visible notification after retry. Return 429 then 200, persistent 500 and permanent 400. Verify retry bounds, durable quarantine, operator signal and replay with the same key. Registration and counts must progress independently.

## T09 · Engineering and deployment gates

- ArchUnit checks inward dependencies and independent service domains. BlockHound or equivalent instrumentation detects blocking on reactive threads. Slow consumers under load must respect configured concurrency and queue limits. Verify ordering per partition.
- Check every business route with missing and wrong keys. Inspect logs, errors, metrics, images and tracked files for leaked secrets or clinical data. Follow one correlation ID from POST through alert receipt.
- Verify health probes, classification and escalation counters and LLM timer across success and failure. Interrupt PostgreSQL and verify Triage readiness fails without restart loops.
- Run the README from a clean checkout. Repeat authenticated registration, GET, PATCH, report, both assistant routes and an alert on AKS with synthetic data. Record image digest, revision, test reports, redacted HTTP results, receiver receipt and Azure URL. Mark blocked checks explicitly.

## Compose-backed integration suites

`TriageFlowIntegrationTest` and `AssistantFlowIntegrationTest` run against the local Compose dependencies when `CEIBA_COMPOSE_INTEGRATION=true`. They verify registration persistence and audit/outbox rows, valid then invalid transitions, Kafka-to-Redis count changes, stale event idempotency, exact no-protocol abstention and the provider-unavailable response. A clean normal test run skips these environment-dependent suites unless the flag is set.


## Hetzner Kubernetes runtime checks · 2026-12-23

- **PVC binding:** Passed. PostgreSQL 2 GiB, Kafka 5 GiB, and Redis 1 GiB PVCs were Bound in `vidacruz` using `csi-rawfile-default`.
- **Kafka restart:** Passed. A synthetic `restart-proof` record in `persistence-probe` was produced, the `kafka-0` pod was deleted, and the record was read after the StatefulSet recreated the pod. Existing Kafka KRaft data was copied to the PVC during migration.
- **Redis restart:** Passed. A synthetic key survived deleting and recreating `redis-0`; the key was removed after verification.
- **Public HTTPS edge:** Passed. `http://vidacruz.adrenocromo.com/` returned a redirect; HTTPS root returned 200; missing-key API calls returned 401; authenticated Assistant status and operations report returned 200.
- **Still open:** recurring off-host backup and restore; node loss; multi-node availability; ingress-controller behavior; broader T01–T09 acceptance suite.

- **PostgreSQL pod restart:** Passed. A synthetic row in `ops_recovery_probe` remained after Kubernetes recreated `postgres-0` on the same bound 2 GiB PVC. The probe table is removed after backup validation.
- **PostgreSQL dump and restore:** Passed. The custom-format archive passed `pg_restore --list`, restored into an isolated temporary database, and had matching row counts for visits, audit, and outbox. The systemd service completed successfully and the daily timer is enabled.
- **One-time off-host copy:** Passed. A private Drive copy was downloaded and its 7,703-byte size and SHA-256 matched the server archive. Recurring off-host upload remains unverified because the server has no Drive OAuth client/configuration.

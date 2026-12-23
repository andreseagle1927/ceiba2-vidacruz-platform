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

## Provider clarification and final readiness pass · 2026-12-23

- **Submission target:** The project owner relayed that the evaluator accepts Hetzner, so the existing HTTPS deployment is the target; Azure is an optional infrastructure path. This is based on user-provided evaluator guidance, not an evaluator artifact stored in the repository.
- **Live edge recheck:** Passed. HTTPS `/` returned `200`, HTTP `/` returned `301`, and unauthenticated `/asistente/estado-urgencias` and `/triage/pacientes` each returned `401`.
- **Java unit run:** `./mvnw test` passed. Triage: 64 passed and 8 environment-gated integration tests skipped. Assistant: 9 passed and 2 integration tests skipped.
- **Isolated dependency integration run:** `./tests/run-compose-integration.sh` passed. Triage: 72 passed. Assistant: 11 passed. Its own PostgreSQL, Kafka, Redis containers and network were removed after completion.
- **Alert receiver:** `npm test` passed, 8 tests.
- **Azure Terraform:** `terraform init -backend=false`, `terraform fmt -check`, and `terraform validate` passed with pinned `hashicorp/azurerm` 4.59.0. No Azure plan or apply was run because signup did not result in an accessible subscription.
- **Shared static checks:** AWS Terraform formatting and validation, Azure deployment script shell syntax, and `git diff --check` passed.
- **Readiness boundary:** These checks support submission on the accepted Hetzner target. They do not close the production hardening items below (off-host recurring backup, node-loss recovery, high availability, load/failure coverage, or clinical review).

## Live synthetic transaction walkthrough · 2026-12-23

- **Authentication (before Vault cutover):** Passed using the API key read in-place from the Hetzner Kubernetes Secret. The key was not printed or transferred to the workstation. The first Python precheck returned `403` because its default user-agent was rejected; repeating with a curl-like user-agent returned `200`. The workstation `.env` key was confirmed valid before the write.
- **Registration and readback:** Passed. Synthetic visit `b5e26eef-f296-4be6-a547-d505edff9941` was created with HTTP 201 as `NO_URGENTE` and a 60-minute SLA, then retrieved with HTTP 200. No real person data was used.
- **Event projection:** Passed. The Assistant's Redis urgency projection reflected the new active visit after the Triage outbox/Kafka event. After discharge, the active `NO_URGENTE` count returned to zero.
- **Lifecycle validation:** Passed. `REGISTRADO -> EN_CONSULTA -> ALTA` returned HTTP 200 at each step. Repeating the discharge returned HTTP 409 with `TRANSICION_INVALIDA`.
- **Report and Assistant:** The operational report returned HTTP 200 with one hourly row and two total visits in the queried hour. The unsupported driving-license question returned the exact abstention with no sources.
- **Data retention:** The synthetic row remains stored in `ALTA`; the API has no delete endpoint. It is clearly labeled `Synthetic Demo` and should remain classified as test data.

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
- Run the README from a clean checkout. Repeat authenticated registration, GET, PATCH, report, both assistant routes and an alert on Hetzner with synthetic data. If the optional Azure path is provisioned later, repeat the checks on AKS and record its image digests and URL as separate evidence.

## AWS fallback preparation · 2026-12-23

- **Infrastructure code prepared:** `deploy/aws/terraform` describes a restricted EKS control plane, one worker, ECR repositories, Pod Identity for the EBS CSI driver, and encrypted gp3 storage. Application deployment reuses the existing Kubernetes manifests.
- **Plan remains uncreated:** No Terraform plan was applied. No AWS EKS cluster, EC2 node, ECR repository, load balancer, DNS record, or AWS IAM role has been created by this work.
- **Account facts checked in the AWS console:** Free Plan, USD 100 credit balance, 183 days remaining; the active CloudShell identity was the account root principal. No EC2 instances or EKS clusters were returned in `us-east-2`.
- **Release status:** AWS path is not runtime-validated and has no AWS public API URL or TLS ingress. It is not the selected deployment. The Hetzner endpoint is used under the evaluator exception relayed by the project owner; the source brief itself names Azure.
- **Cost gate:** EKS standard control plane alone is USD 0.10/hour (approximately USD 73 per 730-hour month), before worker, storage, networking, or any public ingress. Review the account's live credit balance and the generated Terraform plan before creation.

## Local AWS emulator · 2026-12-23

- **AWS Emulator installation:** Passed. AWS Emulator 1.0.1371 runs under the user systemd manager at `https://127.0.0.1:9297`; telemetry is disabled in the project launcher. AWS CLI 2.44.7 is installed under `~/.local/bin`.
- **Emulator health:** Passed over its generated local HTTPS certificate.
- **EKS API:** Passed `aws eks list-clusters`; returned an empty local list. No real EKS cluster was created, and no local Kubernetes cluster was created.
- **ECR API:** Passed local repository create, describe, and delete. The test script clears inherited AWS credentials and profiles, then forces the emulator endpoint.
- **Limit:** This checks API workflows only. It does not validate real AWS IAM, Terraform deployment behavior, EKS worker networking, Kubernetes runtime, storage, or availability.
- **Azure Terraform:** Provider `hashicorp/azurerm` v4.59.0 installed from the Terraform registry; `terraform fmt -check` and `terraform validate` passed with backend disabled. No `terraform plan` was run because the Azure signup did not produce an accessible subscription.
- **Submission provider:** The project owner reports evaluator guidance accepting Hetzner. The public HTTPS app and authenticated route checks are recorded below; Azure provisioning is optional.
- **OpenStack on Hetzner:** Not installed. Read-only host inspection found an actively shared server running many application containers, load average 7.58/9.37/10.39 on 12 CPUs, and 4 GiB swap fully consumed. An OpenStack all-in-one install changes host virtualization and networking and could disrupt these services; use a separate test node for a safe trial.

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

## Swagger and Vault integration (2026-12-23)

- Added `api/openapi.yaml` for Triage and Assistant operations, request/response schemas, API-key security and common errors.
- Added Springdoc WebFlux UI to both canonical services. Public HTML redirects to each UI's `index.html`; service OpenAPI JSON routes return 200 while business routes still require `X-API-Key`.
- Added Spring Cloud Vault Kubernetes-auth profiles and separate least-privilege roles for Triage, Assistant, the alert receiver and the PostgreSQL initializer.
- Deployed Vault with TLS, one-node Raft PVCs, KV v2, Kubernetes auth and persistent file audit logging. Migrated and compared the existing application records in memory without displaying values.
- Restarted all four consumers after deleting the source Kubernetes Secret. PostgreSQL, Triage, Assistant and alert receiver all returned Ready; a subsequent restart of all consumers also succeeded with that Secret absent.
- Revoked the temporary root token and removed its local temporary file. Remote `.env` files were removed. The local ignored `.env` now has development-only values.
- Public Swagger UI checks followed redirects and returned 200 for both services. The OpenAPI JSON paths returned 200.
- `node tests/live-endpoint-smoke.mjs` — **18 checks passed, 0 failed** after the Vault rollout, including protected routes and a 25-request bounded read burst (concurrency 5; p50 299 ms, p95 951 ms).
- `node --test alert-receiver/server.test.js` — **10 tests passed, 0 failed**, including Vault bootstrap behavior.
- Kubernetes manifests and Vault values parsed successfully as YAML; shell syntax checks and Python compilation passed.
- Limits: Hetzner and Vault are single-node. Raft PVCs do not provide host-loss recovery, no recurring off-host Vault snapshot is configured, and the age-encrypted Shamir recovery files are still co-located on an unencrypted laptop disk. Move shares to separate offline encrypted storage and add/rehearse encrypted off-host snapshots before treating this as production-ready.

## Public Swagger deployment (2026-12-23)

- Deployed the Springdoc-enabled Triage and Assistant images to the Hetzner Kubernetes cluster and reloaded the existing Nginx edge after `nginx -t` succeeded.
- Public Triage UI: `https://vidacruz.adrenocromo.com/docs/triage/swagger-ui.html` returned 302 to `/docs/triage/swagger-ui/index.html`; the UI HTML, CSS/JS assets and `/docs/triage/v3/api-docs/swagger-config` returned 200.
- Public Assistant UI: `https://vidacruz.adrenocromo.com/docs/assistant/swagger-ui.html` returned 302 to `/docs/assistant/swagger-ui/index.html`; its UI HTML, CSS assets and `/docs/assistant/v3/api-docs/swagger-config` returned 200.
- Swagger config points each UI to its service-specific OpenAPI path. Unauthenticated Triage report and Assistant status requests still returned 401.
- Kubernetes rollout completed successfully for Triage, Assistant, and alert receiver. The application DB/Kafka/Redis workloads remained Ready.
- Validation suite passed before deployment: Triage 75 tests, Assistant 14 tests, with zero failures/errors/skips.

## Additional endpoint, load and failure checks (2026-12-23)

### Public endpoint smoke and bounded read load

- `node tests/live-endpoint-smoke.mjs` against `https://vidacruz.adrenocromo.com` — **18 checks passed, 0 failed**. Covered missing/wrong API keys on both services, five urgency-count keys, correlation-ID echo, malformed and unknown visit IDs, invalid registration, unknown transition, blank and unsupported Assistant questions, privacy-safe error/abstention bodies, and valid/invalid report ranges and report ordering.
- Bounded read sample — **25 authenticated Assistant count reads**, concurrency **5**, all HTTP 200; observed p50 **226 ms**, p95 **604 ms**. This is a small smoke sample, not a capacity or SLA result. No 429 was observed, and no application rate limiter was found in the current service source.
- HTTPS edge — TLS 1.2 and TLS 1.3 handshakes passed; plain HTTP root returned **301** to HTTPS.
- The live checks used only GETs and invalid requests rejected with 400; they did not stop or restart public dependencies. The earlier live Postman collection run passed **13 requests / 25 assertions**, including the lifecycle and provider-backed query. That run created one synthetic visit that remains in the live database because there is no delete endpoint.

### Alert receiver and failure injection

- `npm test` in `alert-receiver/` — **8 passed** using the receiver's unit-test Redis double.
- `npm audit --omit=dev --json` in `alert-receiver/` — **0 known vulnerabilities** across 10 production dependency entries. No Java dependency vulnerability scanner is configured or available in this checkout, so this is not a full-project SCA result.
- `bash tests/run-alert-receiver-integration.sh` — final result **11 passed, 0 failed** against a disposable real Redis + HTTP receiver stack. It verifies readiness, authentication, first delivery and idempotent replay, listing, Redis stop/recovery, and alert retention across restart with AOF enabled.
- The first real Redis outage attempt exposed a bug: readiness returned 503, but `GET /alerts` timed out because node-redis queued commands while disconnected. Setting `disableOfflineQueue: true` makes the receiver return its existing `ALERT_STORE_UNAVAILABLE` 503 path promptly. The test passed after the fix.
- `MedicalAlertConsumerTest.redeliveryAfterTransientServerErrorCanSucceedWithTheSameIdempotencyKey` — passed with an HTTP test double: 503 first attempt, then 202 on redelivery, retaining the same event ID and authentication header. This tests retry classification/redelivery compatibility; the live Kafka retry/DLT path was not fault-injected end to end.

### Current local Java regression snapshot

- `./mvnw clean verify` — **90 tests, 0 failures/errors, 12 environment-gated integration tests skipped**; includes both ArchUnit rule suites and clean JaCoCo reports.
- `./tests/run-compose-integration.sh` — **90 tests, 0 failures/errors/skips** against isolated PostgreSQL, Kafka and Redis, including concurrent one-time escalation and the current Swagger/API-key checks.
- `git diff --check` — passed.

### Conclusion and remaining limits

Authentication, endpoint contracts, safe error bodies, low-concurrency read behavior, service-level escalation concurrency, and receiver Redis failure/recovery now have recorded passing evidence. The Redis outage test found and verified a concrete receiver fix. The 25-request burst provides no heavy-load evidence; rate limiting is not configured. We did not inject PostgreSQL or Kafka outages into the live deployment, run a long soak or high-volume test, perform a formal penetration/dependency scan, or verify the complete Kafka retry-to-DLT path with a controllable receiver. Those remain open checks and must run in isolated or approved staging infrastructure.

## Isolated end-to-end transaction simulation · 2026-12-23

### Scope and reproducibility

Run `bash tests/run-e2e-transaction.sh` from the repository root. The runner builds the current Triage and Assistant application images and starts disposable PostgreSQL 16, Kafka 3.9, Redis 7, and alert receiver services under the Compose project `ceiba2-e2e-transaction`. Host ports are 38080 (Triage), 38081 (Assistant), and 38090 (receiver). Its synthetic API key is test-only. It does not read `.env`, contact the live HTTPS endpoint, or share persistent data with other Compose stacks. An exit trap removes this named stack, network, containers, and its volumes; locally built images remain cached.

### Flow exercised

1. Register a synthetic CRITICO visit over the protected Triage HTTP API, verify HTTP 201, visit ID/version, and correlation ID.
2. Follow the registration event through the durable PostgreSQL outbox and Kafka topic `triaje.eventos` into Assistant's Redis urgency-count projection.
3. Transition the visit to consultation and discharge; verify resulting versions, consultation timestamp, three audit events, and three published outbox records.
4. Register a second synthetic CRITICO visit, age only that isolated test row past the escalation threshold, and let the scheduler escalate it. Follow the escalation event to the authenticated alert receiver; check the alert event ID matches the database event, the visit remains counted until discharge, and the alert is retained without synthetic patient name or complaint.
5. Discharge the second visit and verify three total published outbox records (registration, escalation, discharge), with no duplicate/erased alert.

### Result

- `node tests/e2e-transaction.mjs` against the freshly built isolated services: **19 passed, 0 failed**.
- Verified every service health endpoint; registration and lifecycle transitions; Kafka-to-Redis projection changes; outbox publication and audit persistence; scheduler escalation; authenticated webhook delivery and event-ID correlation; privacy-safe alert snapshot; discharge behavior.
- No clinical or real patient data was used. The test row aged to trigger the timer exists only in the disposable database and is removed by runner cleanup.

### Debugging evidence and developer conclusion

The first runner attempt stopped at readiness: Spring Boot services were still initializing when the 20-second poll ended. Their logs later showed actuator exposure followed by successful Kafka group assignment, and `/actuator/health` returned 200 once startup completed. Increased the readiness/event polling ceiling to 90 seconds; the full transaction then passed all 19 assertions. Also corrected the HTTP helper to retain response headers so correlation-ID echo can actually be asserted. The alert receiver image initially failed to build because its Dockerfile copied a nonexistent `vault-bootstrap.js`; corrected the copy list. The first build context also included generated Terraform provider binaries; added `.dockerignore` exclusions for `.terraform`, targets, node modules, and other generated outputs, reducing the context to roughly 115 KB.

**Developer handoff:** The current end-to-end happy path is verified locally from REST registration through durable outbox, Kafka, Redis counts, lifecycle changes, scheduled escalation, and alert receipt. The isolated suite is repeatable via `bash tests/run-e2e-transaction.sh`. Keep this test in the pre-release gate. This result does not prove Kafka broker failover, PostgreSQL/Kafka outage recovery, consumer retry-to-DLT behavior against a live broker, high-volume capacity, multi-node operation, or production alert delivery; those require separate fault-injection/load tests. The earlier 90-test Java run and receiver integration suite remain separate evidence and should not be conflated with these 19 end-to-end assertions.

## Verification refresh · 2026-12-23

The following results were rerun against this checkout during the current review:

- `bash tests/run-e2e-transaction.sh` — **19 passed, 0 failed**. The runner removed its containers, network, and volume(s) after completion. Locally built images may remain cached.
- `./mvnw clean verify` — **90 tests, 0 failures/errors, 12 integration tests skipped** because this command does not enable the disposable dependency stack.
- `./tests/run-compose-integration.sh` — **90 tests, 0 failures/errors/skips** against disposable PostgreSQL, Kafka, and Redis.
- `npm test --prefix alert-receiver` — **10 passed, 0 failed**. This supersedes the earlier 8-test snapshot above; the two additional tests cover Vault bootstrap behavior.
- `bash tests/run-alert-receiver-integration.sh` — **11 passed, 0 failed** against disposable Redis and receiver services, including outage, recovery, and AOF persistence.
- `npm audit --omit=dev` in `alert-receiver/` — **0 known vulnerabilities** in the receiver's production dependency tree. This is not a Java or whole-repository dependency scan.

The public endpoint smoke suite remains a previously recorded run, not a fresh run in this refresh. Its 25-read latency figures appear in two recorded samples: p50 226 ms / p95 604 ms and p50 299 ms / p95 951 ms. Treat them as separate small observations; neither is an SLA or capacity result. The HTTP contract checks passed in the recorded 18-check run.

### Production smoke rerun

- Read-only production verification confirmed all six VidaCruz workload pods and Vault pod Ready on Hetzner. Public Triage and Assistant Swagger URLs redirected to their UI pages, which returned 200.
- `node tests/live-endpoint-smoke.mjs` ran against `https://vidacruz.adrenocromo.com` with the API key obtained at runtime via the Assistant Kubernetes service account's Vault role. **18 checks passed, 0 failed.** The credential was not printed or written to disk.
- The suite checked authentication rejection, urgency counts, correlation-ID propagation, invalid and unknown identifiers, rejected registration and lifecycle state, Assistant validation/abstention, operational-report ordering, and a 25-request bounded authenticated GET burst. All GETs returned 200; observed p50 **230 ms**, p95 **682 ms**.
- The suite's POST was deliberately invalid and rejected with 400 before creating a visit. This run did not restart or alter production workloads or persistent records.
- The first GitHub Actions run exposed that the integration runner depended on `rg`, which was not installed on the hosted runner. Replaced that readiness check with POSIX `grep`; rerunning `bash tests/run-compose-integration.sh` locally then passed **90 tests, 0 failures/errors/skips** and cleaned up its disposable stack.

# VidaCruz WebFlux challenge

Two Spring Boot 3.5 / Java 21 WebFlux services. Local Compose starts PostgreSQL, Kafka, Redis, the APIs and an alert receiver. Every business API requires `X-API-Key`; configure `APP_API_KEY` and `DB_PASSWORD` in `.env`. The Assistant uses Spring AI with OpenRouter's free model router. Set `LLM_API_KEY` and `LLM_ENABLED=true` to enable supported protocol questions. With the model disabled, in-corpus questions return 503 and out-of-corpus questions still abstain without contacting a provider.

## Current production status · 2026-12-23

VidaCruz is live at [vidacruz.adrenocromo.com](https://vidacruz.adrenocromo.com). In the latest production check, the Triage, Assistant, alert receiver, PostgreSQL, Kafka and Redis pods were all `1/1 Running`; Vault was also `1/1 Running`. The public root returned HTTP 200, and both [Triage Swagger](https://vidacruz.adrenocromo.com/docs/triage/swagger-ui.html) and [Assistant Swagger](https://vidacruz.adrenocromo.com/docs/assistant/swagger-ui.html) loaded successfully.

The live endpoint smoke suite passed **18/18 checks** against production. It checked API-key rejection, urgency counts, correlation IDs, request validation, error privacy, assistant abstention and report ordering. A bounded burst of 25 authenticated GET requests at concurrency 5 returned HTTP 200; observed p50 was 230 ms and p95 was 682 ms. This small sample does not measure capacity or establish an SLA. The suite's invalid registration request was rejected with HTTP 400 and did not create a visit.

The source repository is [private on GitHub](https://github.com/andreseagle1927/ceiba2-vidacruz-platform), branch `main`. Commit [`1d535cd`](https://github.com/andreseagle1927/ceiba2-vidacruz-platform/commit/1d535cd43a6a38626c02b3c921bea87911b6539c) is the latest push. [GitHub Actions run 2](https://github.com/andreseagle1927/ceiba2-vidacruz-platform/actions/runs/51435780430) passed Terraform validation, Java verification, alert receiver tests and PostgreSQL/Kafka/Redis integration tests.

**Deployment provenance:** the live application is responding, but its Kubernetes image references are mutable `latest` tags and do not record a source commit. This verification checked the live service; it did not redeploy production. The currently running images therefore have not been proven to correspond exactly to the latest GitHub commit. Add immutable image tags or digests and record the source SHA during deployment to establish that link.

**Operational limits:** this is a live single-node deployment, not a highly available or clinically certified service. A host loss can affect the applications, Vault and local persistent volumes. The smoke burst is not a load or soak test, and PostgreSQL/Kafka production outage recovery and full retry-to-DLT behavior remain unverified. See [test-validations.md](test-validations.md) and [deploy/vault/README.md](deploy/vault/README.md) for evidence and recovery limits.

## Run locally

Install Docker Engine with Compose v2. Copy `.env.example` to `.env`, replace the API key and database password placeholders, and configure an OpenRouter key if provider-backed answers are wanted. Then run

```sh
cp .env.example .env
docker compose up --build -d
```

The APIs use host ports 18080 (Triage) and 18081 (Assistant), and the local alert receiver uses 18090. Build and unit tests run with `./mvnw test`; all dependency-backed integration suites run with `./tests/run-compose-integration.sh`. Alert receiver tests run with `cd alert-receiver && npm ci && npm test`. HTTP acceptance checks for Postman are documented in [postman/README.md](postman/README.md).

Register an exercise patient

```sh
curl -i http://localhost:18080/triage/pacientes \
  -H 'X-API-Key: local-dev-key' -H 'Content-Type: application/json' \
  -d '{"nombreCompleto":"Caso Uno","edad":40,"frecuenciaCardiaca":130,"presionSistolica":180,"presionDiastolica":110,"spo2":97,"temperatura":36.8,"dolor":8,"gcs":15,"quejaPrincipal":"Dolor torácico"}'
```

Implemented features include validation and RN-01 classification, persisted registration and lookup, valid lifecycle transitions, append-only audit inserts, registration/transition/escalation outbox records, periodic SLA escalation, Kafka publication, Kafka-to-Redis active visit counts, an OpenAI-compatible protocol-section selector with a Resilience4j circuit breaker, API key filters, actuator health, and an hourly PostgreSQL SQL report. The report accepts offset timestamps in `desde` and `hasta`.

## Architecture

```mermaid
flowchart LR
  Client --> T[Triage WebFlux]
  T -->|R2DBC| DB[(PostgreSQL)]
  T -->|outbox publisher| K[Kafka triaje.eventos]
  Client --> A[Assistant WebFlux]
  K -->|Kafka consumer| A
  A -->|versioned projection| R[(Redis)]
  A -->|evidence-constrained protocol lookup| L[OpenAI-compatible LLM]
  K -->|escalation consumer| W[Alert receiver]
  W --> R
```

The requirement-level design is in [spec.md](spec.md). Architecture decisions are recorded in [ADR-0001](docs/adr/0001-service-boundaries-and-storage.md), [ADR-0002](docs/adr/0002-grounded-protocol-assistant.md), and [ADR-0003](docs/adr/0003-escalation-alert-delivery.md). Triage uses a PostgreSQL transactional outbox and Kafka; Assistant uses a Redis projection. The protocol assistant retrieves from the seven-section corpus and returns exact selected section text with citations.

## Delivery status and remaining requirements

The local Compose stack and isolated integration runner have been verified. Tests cover classification, missing fields, lifecycle transitions, report query, outbox lease/retry, SLA escalation, Kafka-to-Redis counts, stale-event idempotency, all seven corpus sections, unsupported questions, exact citation extraction, and provider-unavailable behavior. Live local smoke checks with the free provider returned exact cited corpus sections for three supported questions and abstained for an unsupported diabetes question. Custom Micrometer metrics expose classification and escalation counts, alert retries and dead letters, LLM outcome timers and breaker state, and oldest outbox age.

Architecture rules run as ArchUnit tests in both Java services. `./mvnw verify` also writes per-service JaCoCo HTML and XML reports under each module's `target/site/jacoco/`. To enable SonarQube analysis in GitHub Actions, configure repository variables `SONAR_HOST_URL` and `SONAR_PROJECT_KEY` and secret `SONAR_TOKEN`; analysis runs on pushes after the JaCoCo reports are generated. A Sonar server/project is required for a remote quality gate.

The Hetzner single-node Kubernetes deployment runs behind HTTPS at `https://vidacruz.adrenocromo.com`. Based on the evaluator guidance the project owner relayed, Hetzner is accepted as the deployment provider, so Azure is not a release gate. Azure AKS and ACR Terraform is included as an optional path but cannot be applied until Azure account signup and subscription access succeed. The account signup returned a tenant/application access error, described in [the Azure runbook](deploy/azure/README.md). Remaining work for a production-quality service includes recurring off-host backup synchronization, multi-node/node-loss recovery, broader load and failure-injection coverage, and stronger identity and authorization than the current shared API key. The application is a challenge implementation, not a clinically certified system. The Redis projection and alert storage still need a tested full disaster-recovery procedure.

See [test-validations.md](test-validations.md) for verified checks and remaining acceptance coverage, [plan.md](plan.md) for delivery status, [deploy/azure/README.md](deploy/azure/README.md) for Azure AKS and ACR Terraform, and [deploy/aws/README.md](deploy/aws/README.md) for the optional AWS EKS path.

## Integration tests

The integration runner starts a separate PostgreSQL, Kafka and Redis stack on isolated host ports, reads the rendered Compose database password into the Maven process without printing it, and removes only that test stack when the run ends. It does not share database rows or Kafka claims with the development services.

```sh
./tests/run-compose-integration.sh
```

The integration suites remain skipped during a plain `./mvnw test`. The runner sets `CEIBA_COMPOSE_INTEGRATION=true` and uses separate PostgreSQL, Kafka and Redis ports for deterministic execution.
To run one service's integration suite independently, set `CEIBA_TEST_MODULE`, for example `CEIBA_TEST_MODULE=assistant-service ./tests/run-compose-integration.sh`.

To test the alert receiver against disposable real Redis, including outage/recovery and AOF persistence, run `bash tests/run-alert-receiver-integration.sh`. To simulate a complete isolated transaction through PostgreSQL/outbox, Kafka, Redis projection, timed escalation, and alert receiver, run `bash tests/run-e2e-transaction.sh`; it builds the app images, uses dedicated ports 38080–38090 and removes only its Compose stack and volumes at exit. Public endpoint smoke checks are documented in [test-validations.md](test-validations.md) and can be run with `node tests/live-endpoint-smoke.mjs`.


## Kubernetes deployment

`deploy/k8s` contains a single-node local development stack with PostgreSQL, Kafka, Redis, both APIs, and a local alert receiver. After creating `.env`, run `./deploy/k8s/deploy-local.sh`. It builds and loads images into kind, creates a Kubernetes Secret without printing its data, applies resources, then waits for rollouts. Access APIs with port forwarding

```sh
kubectl -n vidacruz port-forward service/triage 18080:8080
kubectl -n vidacruz port-forward service/assistant 18081:8081
```

The app images use local image tags. For AKS, push them to Azure Container Registry and update `deploy/k8s/apps.yaml` to use those registry-qualified tags. The included Kafka, Redis and PostgreSQL manifests are single-replica development configurations. Each now requests a persistent volume (Kafka 5 GiB, Redis 1 GiB, PostgreSQL 2 GiB) from the cluster default storage class. This protects pod-restart recovery on the single node; it does not provide node-loss protection, backups, replication, or production-grade availability.

The Hetzner single-node cluster is deployed in namespace `vidacruz`. Its PostgreSQL, Kafka and Redis PVCs are bound to `csi-rawfile-default`. This is a development deployment; the single node and local rawfile volumes do not protect against host loss.

To deploy the application onto the configured Hetzner Kubernetes cluster, transfer the project source without `.env` and run `./deploy/k8s/deploy-hetzner.sh` on the host. The script builds images directly from their Dockerfiles, imports them into the Kubernetes containerd store, applies namespace-scoped resources, and waits for rollouts. Production credentials are read from Vault; they are not needed to build images. Keep `.env` private and do not commit it. The server edge is Nginx because ports 80 and 443 are already owned by the host Nginx service. Install the HTTPS proxy with `./deploy/k8s/deploy-edge-hetzner.sh` on the server after transferring the tree. It routes `/triage/` and `/asistente/` to the cluster services and redirects HTTP to HTTPS. The public domain is `https://vidacruz.adrenocromo.com`; business routes require `X-API-Key`. This is host-level TLS proxying, not a Kubernetes Ingress controller.


### Hetzner runtime evidence (2026-12-23)

- All six workloads were Ready after deployment. PVCs `data-postgres-0` (2 GiB), `data-kafka-0` (5 GiB), and `data-redis-0` (1 GiB) were Bound.
- Kafka retained its existing KRaft data during migration. A synthetic probe record and a Redis key survived deleting and recreating their pods. The probe key was removed after verification.
- HTTPS redirect, the public API root, unauthenticated 401 responses, authenticated assistant status (200), and authenticated operations report (200) were verified through the domain.
- DNS is proxied by Cloudflare. The origin certificate was provisioned with Certbot and the host Nginx config is in `deploy/nginx/vidacruz.conf`.
- No node-loss recovery, multi-node failover, Kubernetes Ingress-controller, Azure deployment, or full clinical validation was performed. PostgreSQL pod restart and isolated backup restore were verified separately below.


### PostgreSQL backup and restore

On Hetzner, `deploy/k8s/backup-postgres-hetzner.sh` streams a PostgreSQL custom-format dump directly from the pod, validates the archive with `pg_restore --list`, writes it with mode `0600` under `/home/andres/backups/vidacruz/postgres`, and removes backups older than 14 days. `deploy/systemd/vidacruz-postgres-backup.timer` schedules this daily at 02:30 UTC with up to 15 minutes of delay. The timer was run successfully through systemd, and its archive was restored to an isolated database with matching row counts for visits, audit, and outbox. These host-local backups help with database-level mistakes but do not survive loss of the Hetzner host. One off-host copy was downloaded and SHA-256 matched the server archive. This is a one-time off-host recovery point; daily upload is not active because the server has no configured Drive OAuth client. The backup script supports recurring upload when `VIDACRUZ_BACKUP_REMOTE` and a private rclone configuration are installed through `/etc/vidacruz/backup.env` and `/home/andres/.config/rclone/rclone.conf`.

To inspect a dump without replacing production, restore it to a temporary database using `pg_restore -U triage --no-owner -d vidacruz_restore_check -`. For disaster recovery into `triage`, pause Triage and Assistant first, take a current dump if the database is readable, and restore the selected archive with `pg_restore --clean --if-exists --no-owner -U triage -d triage -`; then verify records and restart the applications. The production restore command is destructive and must be used only during an intentional recovery.

## API reference and secrets

The versioned combined contract is [api/openapi.yaml](api/openapi.yaml). Each service has a generated interactive Swagger UI and an OpenAPI JSON document. The public paths are `https://vidacruz.adrenocromo.com/docs/triage/swagger-ui.html` and `https://vidacruz.adrenocromo.com/docs/assistant/swagger-ui.html`; local Compose uses `http://localhost:18080/docs/triage/swagger-ui.html` and `http://localhost:18081/docs/assistant/swagger-ui.html`. Use **Authorize** and enter the `X-API-Key`; docs pages are public while business endpoints still require the key. The public routes were deployed and checked on Hetzner on 2026-12-23.

Repository layout and boundary guidance are in [docs/repo-structure.md](docs/repo-structure.md); the 2026-12-23 cleanup decisions are recorded in [docs/repo-cleanup-2026-12-23.md](docs/repo-cleanup-2026-12-23.md). HashiCorp Vault is active on Hetzner with TLS, Raft PVCs, Kubernetes service-account auth, scoped read policies, and audit logging. Triage, Assistant, the alert receiver, and the PostgreSQL initializer have been restarted and verified while the former Kubernetes credential Secret was absent. The remote project `.env` copies were removed; the local `.env` contains development-only values. Operations and recovery limits are documented in [deploy/vault/README.md](deploy/vault/README.md).

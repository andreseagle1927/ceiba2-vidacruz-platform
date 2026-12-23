# VidaCruz WebFlux challenge

Two Spring Boot 3.5 / Java 21 WebFlux services. Local Compose starts PostgreSQL, Kafka, Redis, the APIs and an alert receiver. Every business API requires `X-API-Key`; configure `APP_API_KEY` and `DB_PASSWORD` in `.env`. The Assistant uses Spring AI with OpenRouter's free model router. Set `LLM_API_KEY` and `LLM_ENABLED=true` to enable supported protocol questions. With the model disabled, in-corpus questions return 503 and out-of-corpus questions still abstain without contacting a provider.

## Run locally

Install Docker Engine with Compose v2. Copy `.env.example` to `.env`, replace the API key and database password placeholders, and configure an OpenRouter key if provider-backed answers are wanted. Then run

```sh
cp .env.example .env
docker compose up --build -d
```

The APIs use host ports 18080 (Triage) and 18081 (Assistant), and the local alert receiver uses 18090. Build and unit tests run with `./mvnw test`; all dependency-backed integration suites run with `./tests/run-compose-integration.sh`. Alert receiver tests run with `cd alert-receiver && npm ci && npm test`.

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

The Hetzner single-node Kubernetes deployment runs behind HTTPS. This is a challenge implementation and development deployment, not a production clinical system. Remaining release work includes recurring off-host backup synchronization, multi-node/node-loss recovery, full load and failure-injection coverage, external evaluator/acceptance evidence, and the Azure AKS/registry deployment. Authentication is a shared API key; use stronger identity and authorization before real-world use. The Redis projection and alert storage depend on Redis persistence and still need a tested full disaster-recovery procedure.

See [test-validations.md](test-validations.md) for the verified checks and remaining acceptance coverage, and [plan.md](plan.md) for the delivery status. No Azure endpoint or evaluator repository is available in this workspace.

## Integration tests

The integration runner starts a separate PostgreSQL, Kafka and Redis stack on isolated host ports, reads the rendered Compose database password into the Maven process without printing it, and removes only that test stack when the run ends. It does not share database rows or Kafka claims with the development services.

```sh
./tests/run-compose-integration.sh
```

The integration suites remain skipped during a plain `./mvnw test`. The runner sets `CEIBA_COMPOSE_INTEGRATION=true` and uses separate PostgreSQL, Kafka and Redis ports for deterministic execution.
To run one service's integration suite independently, set `CEIBA_TEST_MODULE`, for example `CEIBA_TEST_MODULE=assistant-service ./tests/run-compose-integration.sh`.


## Kubernetes deployment

`deploy/k8s` contains a single-node local development stack with PostgreSQL, Kafka, Redis, both APIs, and a local alert receiver. After creating `.env`, run `./deploy/k8s/deploy-local.sh`. It builds and loads images into kind, creates a Kubernetes Secret without printing its data, applies resources, then waits for rollouts. Access APIs with port forwarding

```sh
kubectl -n vidacruz port-forward service/triage 18080:8080
kubectl -n vidacruz port-forward service/assistant 18081:8081
```

The app images use local image tags. For AKS, push them to Azure Container Registry and update `deploy/k8s/apps.yaml` to use those registry-qualified tags. The included Kafka, Redis and PostgreSQL manifests are single-replica development configurations. Each now requests a persistent volume (Kafka 5 GiB, Redis 1 GiB, PostgreSQL 2 GiB) from the cluster default storage class. This protects pod-restart recovery on the single node; it does not provide node-loss protection, backups, replication, or production-grade availability.

The Hetzner single-node cluster is deployed in namespace `vidacruz`. Its PostgreSQL, Kafka and Redis PVCs are bound to `csi-rawfile-default`. This is a development deployment; the single node and local rawfile volumes do not protect against host loss.

To deploy the same version onto the configured SSH server's Kubernetes cluster, transfer the committed tree and private `.env` over SSH, then run `./deploy/k8s/deploy-hetzner.sh` on that host. The script builds with rootful Docker, imports images into the Kubernetes containerd store, applies the namespace-scoped resources and waits for rollouts. Keep `.env` private and do not commit it. The server edge is Nginx because ports 80 and 443 are already owned by the host Nginx service. Install the HTTPS proxy with `./deploy/k8s/deploy-edge-hetzner.sh` on the server after transferring the tree. It routes `/triage/` and `/asistente/` to the cluster services and redirects HTTP to HTTPS. The public domain is `https://vidacruz.adrenocromo.com`; business routes require `X-API-Key`. This is host-level TLS proxying, not a Kubernetes Ingress controller.


### Hetzner runtime evidence (2026-12-23)

- All six workloads were Ready after deployment. PVCs `data-postgres-0` (2 GiB), `data-kafka-0` (5 GiB), and `data-redis-0` (1 GiB) were Bound.
- Kafka retained its existing KRaft data during migration. A synthetic probe record and a Redis key survived deleting and recreating their pods. The probe key was removed after verification.
- HTTPS redirect, the public API root, unauthenticated 401 responses, authenticated assistant status (200), and authenticated operations report (200) were verified through the domain.
- DNS is proxied by Cloudflare. The origin certificate was provisioned with Certbot and the host Nginx config is in `deploy/nginx/vidacruz.conf`.
- No node-loss recovery, multi-node failover, Kubernetes Ingress-controller, Azure deployment, or full clinical validation was performed. PostgreSQL pod restart and isolated backup restore were verified separately below.


### PostgreSQL backup and restore

On Hetzner, `deploy/k8s/backup-postgres-hetzner.sh` streams a PostgreSQL custom-format dump directly from the pod, validates the archive with `pg_restore --list`, writes it with mode `0600` under `/home/andres/backups/vidacruz/postgres`, and removes backups older than 14 days. `deploy/systemd/vidacruz-postgres-backup.timer` schedules this daily at 02:30 UTC with up to 15 minutes of delay. The timer was run successfully through systemd, and its archive was restored to an isolated database with matching row counts for visits, audit, and outbox. These host-local backups help with database-level mistakes but do not survive loss of the Hetzner host. One off-host copy was downloaded and SHA-256 matched the server archive. This is a one-time off-host recovery point; daily upload is not active because the server has no configured Drive OAuth client. The backup script supports recurring upload when `VIDACRUZ_BACKUP_REMOTE` and a private rclone configuration are installed through `/etc/vidacruz/backup.env` and `/home/andres/.config/rclone/rclone.conf`.

To inspect a dump without replacing production, restore it to a temporary database using `pg_restore -U triage --no-owner -d vidacruz_restore_check -`. For disaster recovery into `triage`, pause Triage and Assistant first, take a current dump if the database is readable, and restore the selected archive with `pg_restore --clean --if-exists --no-owner -U triage -d triage -`; then verify records and restart the applications. The production restore command is destructive and must be used only during an intentional recovery.

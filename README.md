# VidaCruz WebFlux challenge

Two Spring Boot 3 / Java 21 WebFlux services. This repository is an in-progress implementation of the supplied challenge. Local Compose starts PostgreSQL, Kafka, Redis and both APIs. `X-API-Key` is required on business routes, and `APP_API_KEY` controls it. Provider questions require `LLM_API_KEY`, `LLM_BASE_URL` and `LLM_MODEL` as environment settings. Compose passes the LLM settings from `.env`. Set `LLM_API_KEY` to enable matching clinical questions. Without a provider key, those questions return 503. The known out-of-corpus diabetes query returns the fixed abstention without calling the provider.

## Run locally

Install Docker Engine with Compose v2. From this directory run

```sh
cp .env.example .env
docker compose up --build -d
```

The APIs use host ports 18080 (Triage) and 18081 (Assistant), and the local alert receiver uses 18090 because port 8080 is occupied on the development machine. The local key defaults to `local-dev-key`. Replace it before exposing the services. Build and unit tests run with `./mvnw test`.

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
  K -. planned projection .-> A
  A -. planned read model .-> R[(Redis)]
  A -. planned provider RAG .-> L[LLM]
```

The assignment's intended boundaries and ADRs are described in [spec.md](spec.md). The desired architecture uses domain/application/adapters per service, an outbox for reliable delivery, Redis for the assistant's event projection and evidence constrained RAG. Current code does not yet implement every described component.

## Delivery status and remaining requirements

The local stack has been built and started. A synthetic CRITICO registration returned 201, and the record remained available after restarting Triage. Unit tests pass. The outbox has published a registration event and the Kafka topic exists.

This is not a complete challenge submission. Transition events are not yet added to the outbox, SLA escalation is not yet persisted, assistant counts do not consume Kafka and currently return zeroes, assistant retrieves source sections through an OpenAI-compatible model and returns exact corpus passages with citations. The provider call is protected by a Resilience4j circuit breaker, but needs a configured key and still needs broader anti-hallucination tests, and the alert webhook is not implemented. Auth currently uses a shared API key. Integration tests are limited. A starter AKS manifest is in `deploy/k8s/vidacruz.yaml`. It requires image publishing, external PostgreSQL/Kafka networking, Secret creation and cluster smoke tests. No Azure deployment or evaluator repository has been provided. Do not use this as a clinical system.

See [test-validations.md](test-validations.md) for target acceptance coverage and [plan.md](plan.md) for outstanding implementation steps. No Azure endpoint is available yet.

## Integration tests

Start the Compose dependencies and applications first. The integration tests use the host-facing Kafka listener on port 9094 and PostgreSQL on 5432, then exercise HTTP, R2DBC persistence, Kafka events and Redis projections.

```sh
docker compose up -d
CEIBA_COMPOSE_INTEGRATION=true ./mvnw test
```

The integration suites are skipped during a plain `./mvnw test` unless `CEIBA_COMPOSE_INTEGRATION=true` is set. They use the shared local Compose database and Kafka broker, so run them only against the development stack.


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
- No node-loss, backup restore, multi-node failover, PostgreSQL restart, Kubernetes Ingress-controller, Azure deployment, or full clinical validation was performed.


### PostgreSQL backup and restore

On Hetzner, `deploy/k8s/backup-postgres-hetzner.sh` streams a PostgreSQL custom-format dump directly from the pod, validates the archive with `pg_restore --list`, writes it with mode `0600` under `/home/andres/backups/vidacruz/postgres`, and removes backups older than 14 days. `deploy/systemd/vidacruz-postgres-backup.timer` schedules this daily at 02:30 UTC with up to 15 minutes of delay. The timer was run successfully through systemd, and its archive was restored to an isolated database with matching row counts for visits, audit, and outbox. These host-local backups help with database-level mistakes but do not survive loss of the Hetzner host. A private Drive copy of `vidacruz-postgres-20261223T025309Z.dump` was uploaded to the [VidaCruz PostgreSQL Backups folder](https://drive.google.com/drive/folders/1JgWm4ykTkZQQ-vmapPp9wEzBBupkXk0n), downloaded again, and SHA-256 matched the server archive. This is a one-time off-host recovery point; daily Drive upload is not active because the server has no configured Drive OAuth client. The backup script supports recurring upload when `VIDACRUZ_BACKUP_REMOTE` and a private rclone configuration are installed through `/etc/vidacruz/backup.env` and `/home/andres/.config/rclone/rclone.conf`.

To inspect a dump without replacing production, restore it to a temporary database using `pg_restore -U triage --no-owner -d vidacruz_restore_check -`. For disaster recovery into `triage`, pause Triage and Assistant first, take a current dump if the database is readable, and restore the selected archive with `pg_restore --clean --if-exists --no-owner -U triage -d triage -`; then verify records and restart the applications. The production restore command is destructive and must be used only during an intentional recovery.

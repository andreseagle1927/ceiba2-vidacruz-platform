# VidaCruz · CEIBA2 WebFlux platform

VidaCruz is a reactive triage and clinical protocol assistant built for the CEIBA2 developer challenge. It contains two Java 21 / Spring WebFlux services, PostgreSQL persistence, Kafka event delivery, Redis projections, and an authenticated alert receiver.

> **Production status:** the Hetzner deployment is live and its public routes and API contracts have been checked. It runs on a single node, so it is not highly available or clinically certified. [Current checks and limits](#production-status).

## Contents

- [Get started locally](#get-started-locally)
- [Services and architecture](#services-and-architecture)
- [API reference](#api-reference)
- [Verify changes](#verify-changes)
- [Production status](#production-status)
- [Deployment and secrets](#deployment-and-secrets)
- [Repository map](#repository-map)
- [Project documents](#project-documents)

## Get started locally

### Requirements

- Docker Engine with Docker Compose v2
- Java 21 to run Maven commands
- Node.js and npm to run alert receiver checks

### Start the local stack

Copy the example environment file and replace the API key and database password placeholders. The optional OpenRouter settings are disabled by default.

```sh
cp .env.example .env
```

Start PostgreSQL, Kafka, Redis, Triage, Assistant, and the alert receiver:

```sh
docker compose up --build -d
docker compose ps
```

Local endpoints:

| Service | URL |
| --- | --- |
| Triage API | `http://localhost:18080` |
| Assistant API | `http://localhost:18081` |
| Alert receiver | `http://localhost:18090` |
| PostgreSQL | `localhost:5432` |
| Kafka | `localhost:9094` |
| Redis | `localhost:6379` |

Check API health and the protected urgency-count route. The key comes from your local `.env`; do not use the example placeholder as a shared or production credential.

```sh
curl -i http://localhost:18080/actuator/health
curl -i http://localhost:18081/actuator/health
```

Business endpoints require the `X-API-Key` configured by `APP_API_KEY`. For example, after loading `.env` into your current shell:

```sh
set -a
. ./.env
set +a
curl -i http://localhost:18081/asistente/estado-urgencias \
  -H "X-API-Key: ${APP_API_KEY}"
```

The shared `.env` file is ignored by Git. Never commit production credentials or real patient information.

## Services and architecture

```mermaid
flowchart LR
  Client --> T[Triage WebFlux]
  T -->|transaction| DB[(PostgreSQL)]
  T -->|outbox publisher| K[Kafka: triaje.eventos]
  K -->|versioned events| A[Assistant WebFlux]
  A -->|urgency projection| R[(Redis)]
  Client --> A
  A -->|grounded protocol answer| L[Optional OpenRouter model]
  K -->|escalations| W[Alert receiver]
  W --> R
```

| Component | Responsibility |
| --- | --- |
| Triage | Validates patient registration, classifies urgency, manages visit state, records audit history, emits events, and serves the hourly operational report. |
| PostgreSQL | Stores visits, append-only audit records, and the transactional outbox. |
| Kafka | Delivers versioned visit events to independent consumers. |
| Assistant | Serves urgency counts from the Redis projection and answers supported protocol questions with retrieved source text. |
| Redis | Stores the versioned active-visit projection and alert receiver idempotency state. |
| Alert receiver | Authenticates escalation webhooks and deduplicates delivery by event ID. |
| Vault (production) | Supplies application credentials through Kubernetes authentication and scoped read policies. |

The outbox makes database changes and event publication durable across process restarts. Consumers use event versions and stable IDs to make replay safe. The assistant grounds answers in the bundled seven-section protocol corpus; the optional language model selects eligible sections, and the service returns corpus text rather than generated clinical prose.

## API reference

All business routes require `X-API-Key`.

| Operation | Local route | Description |
| --- | --- | --- |
| Register visit | `POST /triage/pacientes` | Validate and register a visit. |
| Read visit | `GET /triage/pacientes/{id}` | Read the visit and lifecycle state. |
| Change state | `PATCH /triage/pacientes/{id}/estado` | Transition a visit through its allowed lifecycle. |
| Operations report | `GET /triage/reportes/operacion?desde=...&hasta=...` | Return hourly counts and consultation wait statistics. |
| Urgency counts | `GET /asistente/estado-urgencias` | Return the five urgency-level counts. |
| Protocol question | `POST /asistente/consulta` | Return matching protocol sections or abstain when unsupported. |

The service UIs include request and response schemas and an **Authorize** control for `X-API-Key`:

- Production: [Triage Swagger](https://vidacruz.adrenocromo.com/docs/triage/swagger-ui.html) · [Assistant Swagger](https://vidacruz.adrenocromo.com/docs/assistant/swagger-ui.html)
- Local: [Triage Swagger](http://localhost:18080/docs/triage/swagger-ui.html) · [Assistant Swagger](http://localhost:18081/docs/assistant/swagger-ui.html)
- Shared OpenAPI contract: [`api/openapi.yaml`](api/openapi.yaml)
- Postman collection and setup: [`postman/README.md`](postman/README.md)

Swagger pages are public. The business routes remain protected.

### Public links

```text
Production site: https://vidacruz.adrenocromo.com/
Triage Swagger UI: https://vidacruz.adrenocromo.com/docs/triage/swagger-ui.html
Assistant Swagger UI: https://vidacruz.adrenocromo.com/docs/assistant/swagger-ui.html
GitHub repository: https://github.com/andreseagle1927/ceiba2-vidacruz-platform
README: https://github.com/andreseagle1927/ceiba2-vidacruz-platform/blob/main/README.md
OpenAPI specification: https://github.com/andreseagle1927/ceiba2-vidacruz-platform/blob/main/api/openapi.yaml
Test and validation report: https://github.com/andreseagle1927/ceiba2-vidacruz-platform/blob/main/test-validations.md
GitHub Actions verification: https://github.com/andreseagle1927/ceiba2-vidacruz-platform/actions/runs/51435780430
```

## Verify changes

| Check | Command | Recent result |
| --- | --- | --- |
| Java unit/regression verification | `./mvnw clean verify` | 90 tests passed; 12 environment-dependent integration cases skipped. |
| Java dependency-backed integration | `./tests/run-compose-integration.sh` | 90 passed, no failures or skips, against disposable PostgreSQL, Kafka, and Redis. |
| Alert receiver unit tests | `npm test --prefix alert-receiver` | 10 passed. |
| Alert receiver with real Redis | `bash tests/run-alert-receiver-integration.sh` | 11 checks passed, including outage and recovery. |
| Full isolated transaction | `bash tests/run-e2e-transaction.sh` | 19 checks passed across the services and dependencies. |
| Public API smoke checks | `node tests/live-endpoint-smoke.mjs` | Requires `APP_API_KEY`; the recorded production run passed 18 checks. |

The integration and end-to-end runners use disposable stacks and remove their containers, networks, and volumes at exit. They do not use production dependencies. The public smoke suite sends a deliberately invalid registration request that should be rejected before persistence; it also makes GET requests. Review [`test-validations.md`](test-validations.md) for coverage details, dates, and remaining tests.

The private GitHub repository is [andreseagle1927/ceiba2-vidacruz-platform](https://github.com/andreseagle1927/ceiba2-vidacruz-platform). The latest implementation verification passed in [GitHub Actions run 2](https://github.com/andreseagle1927/ceiba2-vidacruz-platform/actions/runs/51435780430), including Terraform validation, Java, receiver, and dependency-backed integration checks. SonarQube runs only when its repository settings and secret are configured.

## Production status

Last checked **2026-12-23**:

- Public root returned HTTP 200. Triage and Assistant Swagger UIs loaded successfully.
- All six application/data pods were `1/1 Running`; Vault was also `1/1 Running`.
- Public API smoke suite: **18/18 passed**. Authentication rejection, urgency counts, correlation IDs, invalid inputs, safe error responses, assistant abstention, and report behavior were checked.
- Bounded read observation: 25 authenticated Assistant GETs at concurrency 5, all HTTP 200; p50 230 ms, p95 682 ms. This is a small sample, not a capacity test or SLA.
- The synthetic invalid registration request returned HTTP 400 and did not create a visit.

The running Kubernetes deployments use mutable `latest` image references. Production was checked but not redeployed during the verification above, and the live images are not stamped with a source commit. The latest GitHub source commit therefore is not proven to be the exact source running in production. Use immutable image digests and record the source SHA during deployment to establish provenance.

This is a live single-node deployment, not a highly available or clinically certified service. Node-loss recovery, production PostgreSQL/Kafka outage recovery, full Kafka retry-to-DLT behavior, high-volume load, and long soak testing remain unverified. A shared API key is the current business-route authentication mechanism.

## Deployment and secrets

- **Hetzner Kubernetes:** current live host. Application manifests are in [`deploy/k8s`](deploy/k8s); the host deployment script is [`deploy/k8s/deploy-hetzner.sh`](deploy/k8s/deploy-hetzner.sh). The server uses Nginx for public TLS and routing; this is not a Kubernetes Ingress controller.
- **Vault:** active on Hetzner for service credentials. See [`deploy/vault/README.md`](deploy/vault/README.md) for authentication, policies, and recovery procedure. Vault and Kubernetes are single-node; off-host Vault snapshot recovery remains open.

- **Azure:** optional AKS and ACR Terraform. No Azure resources were provisioned because the account did not have an accessible subscription. See [`deploy/azure/README.md`](deploy/azure/README.md).
- **AWS:** optional EKS Terraform and a local emulator. No AWS cluster or cloud resources were provisioned. See [`deploy/aws/README.md`](deploy/aws/README.md).

For local development, keep secrets in the ignored `.env`. Production services read credentials from Vault. Do not add `.env`, Terraform state, private keys, recovery shares, or patient records to Git.

PostgreSQL local backup and restore checks are recorded in [`test-validations.md`](test-validations.md). Recurring off-host backup transfer and rehearsed host-loss recovery are still outstanding.

## Application security

The repository now runs CodeQL for Java and JavaScript/TypeScript on pushes, pull requests, and a weekly schedule. Pull requests also receive dependency review; Dependabot checks Maven, npm, Docker base images, Terraform providers, and GitHub Actions weekly. See [SECURITY.md](SECURITY.md) for private vulnerability reporting.

Application containers are configured to run as non-root with read-only root filesystems, dropped Linux capabilities, and runtime-default seccomp. Production secrets are fetched from Vault using scoped Kubernetes service accounts. These controls improve the baseline but do not amount to a security certification or penetration test. The public API still uses a shared API key, has no application-level rate limiter, and has not had a formal penetration test or high-volume abuse test. Kubernetes platform containers and the existing root init containers have not all been hardened to the same level.

## Repository map

| Path | Contents |
| --- | --- |
| `triage-service/` | Triage API, persistence, outbox, reporting, and tests. |
| `assistant-service/` | Assistant API, event projection, protocol retrieval, and tests. |
| `alert-receiver/` | Authenticated, idempotent webhook receiver. |
| `api/` | Versioned OpenAPI contract. |
| `deploy/` | Kubernetes, Vault, Nginx, backup, Azure, and AWS deployment assets. |
| `tests/` | Live smoke checks and disposable integration/E2E runners. |
| `docs/` | Architecture decisions, repository structure, and cleanup record. |

## Project documents

- [`spec.md`](spec.md) — requirements and acceptance behavior.
- [`plan.md`](plan.md) — implementation status and open release work.
- [`test-validations.md`](test-validations.md) — test evidence and known gaps.
- [`docs/repo-structure.md`](docs/repo-structure.md) — module boundaries and repository guidance.
- [`docs/adr/`](docs/adr/) — architecture decisions.
- [`deploy/vault/README.md`](deploy/vault/README.md) — production Vault operations.

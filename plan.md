# Three-day implementation plan

The challenge allows three days. This is a proposed sequence of working commits, with acceptance gates from [test-validations.md](test-validations.md). Status was updated after the Hetzner Kubernetes rollout on 2026-12-23; unchecked items remain open. Use the [specification](spec.md) for contracts and [README](README.md) for architecture decisions.

## Day 1 · Deploy a thin slice and complete visit handling

- [ ] **Bootstrap** — Check GitHub evaluator access, Azure subscription, AKS capacity, registry permissions, DNS/TLS, provider access and a test receiver early. Record blockers. Create Maven wrapper, Java 21 modules, CI verification, dependency rules, configuration validation and secret exclusions.
- [ ] **Runnable skeleton** — Build both images. Compose PostgreSQL, Kafka, Redis, topic initialization, receiver and services with health checks. Add AKS Deployments, Services, probes, resource limits, Secret references and ingress. Test routing to both skeletons before expanding functionality.
- [x] **PostgreSQL PVC and local backup recovery** — PostgreSQL data survived a pod restart. A daily host-local dump runs through systemd; a dump was restored to a temporary database and row counts matched. One private Drive snapshot was uploaded and downloaded with matching SHA-256; recurring off-host sync remains open until server-side Drive OAuth is configured.
- [x] **Kafka and Redis pod-restart persistence** — Both workloads use bound PVCs on the Hetzner single-node cluster. A synthetic Kafka topic record and Redis key survived pod deletion and recreation. PostgreSQL already has a bound 2 GiB PVC, but its restart recovery was not re-tested during this step. This does not cover node loss or backups.
- [x] **HTTPS edge routing** — Host Nginx routes the authenticated Triage and Assistant APIs on `vidacruz.adrenocromo.com`, redirects HTTP to HTTPS, and uses an automatically renewable Certbot certificate. This is a host proxy, not a Kubernetes Ingress controller.
- [ ] **Registration** — Implement value objects and ordered classification against T01–T02. Add migrations for visits, audit and outbox with indexes and runtime permissions. Wire API keys, correlation, error mapping and transactional registration through WebFlux and R2DBC.
- [ ] **Lifecycle** — Implement GET and PATCH, locking, first consultation, audit and event snapshots. Add an outbox relay and freeze JSON fixtures for all four event types.

**Exit evidence** — T01–T03 pass. Demonstrate registration through discharge, inspect corresponding audit rows and Kafka records, and show both services starting from Compose.

## Day 2 · Complete distributed workflows and grounded answers

- [ ] **Escalation and alerts** — Implement configurable scheduling and conditional updates. Deliver webhooks with retry and quarantine. Run T04 and T08 against real persistence and a capture receiver.
- [ ] **Active counts** — Build the assistant projection group, atomic Redis update, readiness checks and replay procedure. Exercise T06 including stale events and broker recovery.
- [ ] **Protocol assistant** — Transcribe and independently compare the seven sections against PDF page 6. Pin the local embedding model and version. Calibrate retrieval, enforce selection and citation validation, and wrap the provider in timeout and breaker policies. Run T05 with doubles and a synthetic live smoke query.
- [ ] **Hourly report** — Implement the parameterized SQL and response mapping. Confirm the T07 oracle and examine query plans.

**Exit evidence** — All six functional requirements work locally. Capture a deduplicated alert, a rebuilt count projection, a cited answer, an abstention, a provider failure and the hourly report.

## Day 3 · Verify resilience, deploy and hand over

- [ ] **Runtime review** — Complete Micrometer instrumentation, structured logs and health checks. Run T09, inspect backpressure and resource use, and repeat rollback and recovery tests. Review domain dependencies, credentials and data exposure.
- [ ] **Release** — Publish immutable images to Azure Container Registry. Provision private dependencies, configure secrets, apply schema migrations and AKS manifests, then check rollout and TLS ingress. Use a controlled evaluation receiver. If smoke tests fail, restore the last working image with a compatible schema and retest.
- [ ] **Independent start** — From a fresh checkout run the documented single Compose command and Maven verification. Repeat the business smoke suite against Azure. Record actual outcomes and links in the README.
- [ ] **Submission** — Verify evaluator repository access, progressive commit history, complete source and automated tests, diagram, ADRs, startup instructions, Azure API URL, deployment manifests and redacted evidence. Provide secrets through a separate private channel.

**Release gate** — T01–T09 have recorded outcomes. All mandatory capabilities must pass before claiming completion. Record any missing external access or failed check as outstanding. A local run alone leaves Azure delivery open.

## Scope control

Protect time for deployment and live verification. Defer optional tracing, extra protocols and additional services if the schedule tightens. If provider access is delayed, continue with test doubles and keep live verification pending. If retrieval misses the reference cases, revise vocabulary and thresholds using held-out Spanish paraphrases while retaining strict evidence checks.

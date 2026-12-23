# Delivery plan and current status

The challenge specification is in [spec.md](spec.md). Acceptance checks and their evidence are in [test-validations.md](test-validations.md). This plan distinguishes implemented local behavior from deployment or reliability work that is still open.

## Implemented and verified locally

- [x] Spring WebFlux services, Compose dependencies, health endpoints, API-key checks, configuration from environment, and Kubernetes manifests.
- [x] Triage classification, registration, lookup, lifecycle transitions, reporting, transactional audit/outbox writes, and persisted SLA escalation.
- [x] Leased, bounded outbox relay; per-visit event ordering; retry with stable event IDs; Kafka consumer retry and dead-letter routing.
- [x] Assistant Kafka-to-Redis active-count projection and protocol-grounded answers with strict selection validation, abstention, timeout/breaker handling.
- [x] Authenticated Redis-backed alert receiver with idempotent writes and readiness/liveness probes.
- [x] PostgreSQL persistent storage and tested local dump/restore on Hetzner; Kafka and Redis pod-restart persistence checks.
- [x] HTTPS host-Nginx routing to the Hetzner Kubernetes services.
- [x] Rebuilt and rolled out the updated Triage, Assistant and alert receiver images to Hetzner; authenticated HTTPS and internal alert readiness checks passed.
- [x] Standard Maven test run and isolated Compose integration suite. See [test-validations.md](test-validations.md) for coverage and exact outcomes.
- [x] Alert receiver unit/HTTP suite: 8 tests pass with `npm test`.
- [x] Spring AI adapter wired to OpenRouter's free model route; three in-corpus live questions returned exact cited sections, and an unsupported question abstained. See [test-validations.md](test-validations.md).

## Remaining work for a production-quality release

- [ ] Configure and verify recurring off-host backup upload. One Drive snapshot was verified; server-side OAuth/rclone configuration is absent.
- [ ] Validate node-loss recovery, multi-node availability, restore automation, and recovery objectives. Current Hetzner cluster is single-node with local PVs.
- [ ] Add load, concurrency, prolonged broker outage, DLT replay/quarantine, Redis rebuild, and full alert delivery failure-injection tests.
- [ ] Complete security review and replace the shared API key with a suitable identity/authorization model for real users. Review TLS between internal services, network policies, RBAC, retention and audit access.
- [ ] Provide the required external evaluator/acceptance evidence. No evaluator repository or acceptance endpoint was available here.
- [ ] Provision and verify Azure Container Registry and AKS deployment. Hetzner is the only live Kubernetes target currently verified.
- [ ] Evaluate retrieval against held-out Spanish paraphrases and pin a stable provider model if the free route changes. Current live smoke checks cover three in-corpus questions and one unsupported question only.
- [ ] Conduct clinical/domain-owner review before any real patient use. This code is an exercise implementation and is not clinically certified.

## Release gate

The implementation and its current Hetzner development deployment are operationally verified, but the assignment submission remains incomplete until an evaluator repository and Azure deployment URL are available. Do not call the project production-ready until the open recovery, security, load, clinical-review and acceptance items above have evidence.

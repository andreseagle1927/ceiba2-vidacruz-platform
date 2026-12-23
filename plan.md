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
- [x] Confirm Hetzner as the accepted hosting provider using evaluator guidance relayed by the project owner; the public HTTPS deployment is verified below.
- [x] Add and locally validate optional Azure AKS and ACR Terraform plus an image-and-manifest deployment script. No Azure resources were created because signup did not yield an accessible subscription.
- [x] Prepare a no-provision AWS EKS fallback: Terraform, ECR image flow, encrypted EBS StorageClass, operator-CIDR restriction, and guarded teardown. No AWS cluster or resource has been created.
- [x] Install and run the local AWS Emulator; verify EKS API listing and ECR create/describe/delete without contacting AWS.
- [ ] Provision the optional AWS EKS path only if needed; review the current Free Plan credit balance and a saved Terraform plan first.
- [ ] Evaluate retrieval against held-out Spanish paraphrases and pin a stable provider model if the free route changes. Current live smoke checks cover three in-corpus questions and one unsupported question only.
- [ ] Conduct clinical/domain-owner review before any real patient use. This code is an exercise implementation and is not clinically certified.

## Release gate

The challenge implementation and its public Hetzner development deployment are operationally verified. According to evaluator guidance relayed by the project owner, Hetzner is an accepted deployment target. Azure Terraform is an optional, unprovisioned path. Production-quality recovery, security, load, and clinical-review items remain open and are not implied by this submission-level deployment acceptance.

## API documentation and Vault follow-up

- Added a versioned OpenAPI 3.1 contract at `api/openapi.yaml` and service-specific Springdoc Swagger UIs. Documentation routes bypass the API-key filter; business operations remain protected and expose the `X-API-Key` scheme. Integration tests passed for both generated docs endpoints and the unauthenticated business-route rejection. Both service UIs are deployed at their public HTTPS paths; HTML, assets, Swagger config, and API-key rejection were checked through Nginx.
- [x] Deployed Vault on Hetzner with TLS, Raft PVCs, Kubernetes auth, scoped policies, and audit logging. Migrated the Kubernetes secret in memory and verified all four consumers after deleting the source Secret.
- [x] Revoked and deleted the temporary Vault root token. Removed the remote project `.env` copies and replaced the local workspace `.env` contents with development-only credentials.
- [x] Removed generated Terraform, Maven, Python, and Node caches; archived and removed the unreferenced duplicate `deploy/k8s/triage-service/` tree.
- [ ] Add encrypted off-host Vault snapshots and rehearse restore. Current Vault is one node with local PVCs; the local recovery shares are age-encrypted to a passphrase-protected SSH key but co-located on an unencrypted laptop disk; move shares to separate offline encrypted storage.

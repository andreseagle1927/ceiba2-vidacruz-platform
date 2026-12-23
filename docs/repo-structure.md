# Repository organization

## Canonical layout

```text
.
├── api/                         # Versioned OpenAPI contract
├── triage-service/              # Triage domain, application, adapters and API
├── assistant-service/           # Assistant domain, application, adapters and API
├── alert-receiver/              # Small Node.js webhook adapter
├── deploy/
│   ├── k8s/                     # Kubernetes app and dependency manifests
│   ├── vault/                   # Vault policies and setup/operations guide
│   ├── aws/                     # Optional AWS Terraform and deployment guide
│   ├── azure/                   # Optional Azure Terraform and deployment guide
│   ├── nginx/                   # Hetzner host edge proxy configuration
│   └── systemd/                 # Host backup timer and service units
├── docs/
│   ├── adr/                     # Accepted architecture decisions
│   └── architecture/            # Context and module boundary documentation
├── postman/                     # Importable API requests and acceptance checks
├── tests/                       # Cross-service integration runner/configuration
├── spec.md
├── plan.md
└── test-validations.md
```

The Maven root is an aggregator only. Keep business rules in the domain package, application orchestration behind use cases, and persistence/network/Kafka implementations at adapter boundaries. HTTP controllers should translate HTTP DTOs to application requests and must not contain classification or persistence decisions. The current modules are small enough that an additional package split should be driven by a concrete boundary rather than created speculatively.

## Source of truth and cleanup

The root `triage-service/` and `assistant-service/` Maven modules are canonical. The deployment directory contains manifests and scripts, not a second Java source tree. The unreferenced duplicate `deploy/k8s/triage-service/` tree was archived outside the checkout at `/home/adrenocromo/orca/archive/CEIBA2-deploy-k8s-triage-service-20261223.tar.gz` and removed from the working tree. Its generated `target/` output was excluded from the archive. Terraform `.terraform/`, Maven `target/`, Python `__pycache__/`, and Node `node_modules/` directories were removed as regenerable artifacts; Terraform lockfiles and all source/configuration were retained.

`api/openapi.yaml` is the cross-service contract. Each running service generates an interactive Swagger UI and its service-specific OpenAPI document from its own controllers. If endpoint behavior changes, update the contract and examples in the same change.

## Practical rules

- Keep environment-specific configuration outside source control; commit only `.env.example` placeholders.
- Keep Terraform state, plans, credentials, generated jars and `target/` out of Git.
- Add a short ADR when a change affects a service boundary, storage model, delivery guarantee, or externally visible API behavior.
- Keep Kubernetes app manifests under `deploy/k8s`; keep cloud-specific resource definitions in that provider's Terraform directory.
- CI should validate the OpenAPI document, build both Java modules, run Node checks, and run isolated dependency-backed integration tests.

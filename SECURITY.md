# Security Policy

## Reporting a Vulnerability

Use GitHub's **Report a vulnerability** feature for this repository so the report remains private. Do not disclose exploit details, credentials, patient data, or production logs in a public issue, pull request, or discussion.

Please include:

- The affected service, route, file, or deployment component and the version or commit tested.
- The security impact and realistic conditions needed to reproduce it.
- Reproduction steps using synthetic data, plus a suggested mitigation if known.

We will acknowledge reports, assess impact, coordinate a fix, and agree on disclosure timing with the reporter. Do not publish a vulnerability before a fix or coordinated disclosure date has been agreed.

## Scope

The repository contains the reactive Triage and Assistant APIs, the alert receiver, Kubernetes and Vault deployment assets, and AWS/Azure infrastructure definitions. The public demo is a software project and is not intended for clinical use or real patient data.

Only assess systems you own or have explicit permission to test. Do not access, modify, retain, or disclose another person's data. Avoid denial-of-service testing, destructive tests, social engineering, and changes to production resources. Use local or disposable test infrastructure with synthetic records.

## Data and Secrets

- Never include real patient or sensitive personal data in reports, test fixtures, screenshots, or logs.
- Never commit API keys, access tokens, Vault material, private keys, Terraform state, or populated environment files.
- Local development credentials belong in ignored local files. The production API key and service credentials are managed through Vault; local keys must not be represented as production credentials.
- If a secret is exposed, report the exposure privately and rotate or revoke the credential through its owning secret store.

## Security Controls and Known Limits

The repository uses API-key checks for business routes, Vault-backed production credentials, non-root application containers, restricted Kubernetes application container settings, CodeQL, dependency review, and Dependabot updates. These are baseline controls; they do not establish compliance, clinical safety, or immunity from vulnerabilities.

Known gaps include shared API-key authentication, no application-level rate limiting, mutable `latest` image references in Kubernetes manifests, single-node production infrastructure, and incomplete hardening of platform containers and init containers. Production outage recovery, high-volume abuse testing, and a formal penetration test remain outstanding. See the README's production and application-security sections for the current operational limits.

## Supported Versions

Security fixes are made against the default branch and the current public deployment source. There is no separate long-term-support release line; use the latest maintained commit and update dependencies through the repository's CI and Dependabot pull requests.

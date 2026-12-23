# ADR-0001: Service boundaries and persistence

- Status: Accepted
- Date: 2026-12-22

## Context

The challenge requires a reactive triage API and an independent clinical assistant. Registration and workflow changes need durable audit history and reliable event delivery. The assistant must construct its count view from events and must never depend on Triage HTTP availability.

## Decision

Run Triage and Assistant as separate Spring WebFlux services. Triage owns PostgreSQL and uses R2DBC for visit, audit and outbox transactions. Kafka carries versioned post-change snapshots. Assistant owns its Redis projection and does not call Triage. A leased transactional outbox publishes each patient version in order.

## Consequences

This keeps writes, audit and event intent atomic and allows consumers to recover independently. Delivery is at least once; event IDs, versions and idempotent consumers handle duplicates. The current Hetzner deployment uses single replicas and local persistent volumes, so it does not provide host-loss availability.

## Rejected alternatives

Directly publishing to Kafka inside the HTTP request can leave a committed visit without an event if the broker is unavailable. Assistant-to-Triage HTTP polling couples read availability to Triage and cannot reproduce historical state reliably.

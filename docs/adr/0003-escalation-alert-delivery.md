# ADR-0003: Escalation alerts over authenticated webhook

- Status: Accepted
- Date: 2026-12-22

## Context

The alert requirement leaves channel and receiver unspecified. An escalation should notify a downstream medical-team system without delaying triage registration or coupling Triage to that receiver's availability.

## Decision

Consume `triaje.eventos` with an independent Kafka group. Ignore non-escalation events. Deliver the minimized escalation snapshot to an authenticated HTTP receiver, with the event ID in `Idempotency-Key`. The receiver validates an allowlist of fields and persists deduplication and event data in Redis. Retry transient delivery failures; permanent consumer failures route to a Kafka dead-letter topic.

## Consequences

Kafka decouples delivery from the request path, and receiver idempotency prevents duplicate visible alerts after retry. Redis must be backed up and restored with its data directory to retain deduplication. The current dead-letter topic has no operator dashboard or managed replay workflow; those remain operational work before production.

## Rejected alternatives

Sending alerts synchronously from the registration endpoint ties patient intake to network and receiver health. Storing deduplication only in process memory loses idempotency after restart.

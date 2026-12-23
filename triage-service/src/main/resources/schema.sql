CREATE TABLE IF NOT EXISTS triage_visit (
 id UUID PRIMARY KEY, patient JSONB NOT NULL, level VARCHAR(24) NOT NULL, sla_minutes INT NOT NULL,
 state VARCHAR(24) NOT NULL, registered_at TIMESTAMPTZ NOT NULL, state_at TIMESTAMPTZ NOT NULL,
 first_consult_at TIMESTAMPTZ, escalated BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_visit_sla ON triage_visit(registered_at) WHERE state='REGISTRADO' AND escalated=FALSE;
CREATE TABLE IF NOT EXISTS triage_audit (
 id BIGSERIAL PRIMARY KEY, event_id UUID, patient_id UUID NOT NULL REFERENCES triage_visit(id), occurred_at TIMESTAMPTZ NOT NULL,
 previous_state VARCHAR(24), new_state VARCHAR(24) NOT NULL, event_type VARCHAR(40) NOT NULL,
 previous_escalated BOOLEAN NOT NULL, new_escalated BOOLEAN NOT NULL, version BIGINT NOT NULL, UNIQUE(patient_id,version)
);
ALTER TABLE triage_audit ADD COLUMN IF NOT EXISTS event_id UUID;
CREATE TABLE IF NOT EXISTS triage_outbox (
 event_id UUID PRIMARY KEY, patient_id UUID NOT NULL, version BIGINT NOT NULL, payload JSONB NOT NULL,
 created_at TIMESTAMPTZ NOT NULL, published_at TIMESTAMPTZ, attempts INT NOT NULL DEFAULT 0,
 UNIQUE(patient_id,version)
);
UPDATE triage_audit audit SET event_id=outbox.event_id
FROM triage_outbox outbox
WHERE audit.patient_id=outbox.patient_id AND audit.version=outbox.version AND audit.event_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_triage_audit_event_id ON triage_audit(event_id) WHERE event_id IS NOT NULL;
ALTER TABLE triage_outbox ADD COLUMN IF NOT EXISTS claim_token UUID;
ALTER TABLE triage_outbox ADD COLUMN IF NOT EXISTS lease_until TIMESTAMPTZ;
ALTER TABLE triage_outbox ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT '-infinity';
CREATE INDEX IF NOT EXISTS idx_triage_outbox_pending
 ON triage_outbox(created_at,event_id) WHERE published_at IS NULL;

CREATE TABLE IF NOT EXISTS triage_visit (
 id UUID PRIMARY KEY, patient JSONB NOT NULL, level VARCHAR(24) NOT NULL, sla_minutes INT NOT NULL,
 state VARCHAR(24) NOT NULL, registered_at TIMESTAMPTZ NOT NULL, state_at TIMESTAMPTZ NOT NULL,
 first_consult_at TIMESTAMPTZ, escalated BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_visit_sla ON triage_visit(registered_at) WHERE state='REGISTRADO' AND escalated=FALSE;
CREATE TABLE IF NOT EXISTS triage_audit (
 id BIGSERIAL PRIMARY KEY, patient_id UUID NOT NULL REFERENCES triage_visit(id), occurred_at TIMESTAMPTZ NOT NULL,
 previous_state VARCHAR(24), new_state VARCHAR(24) NOT NULL, event_type VARCHAR(40) NOT NULL,
 previous_escalated BOOLEAN NOT NULL, new_escalated BOOLEAN NOT NULL, version BIGINT NOT NULL, UNIQUE(patient_id,version)
);
CREATE TABLE IF NOT EXISTS triage_outbox (
 event_id UUID PRIMARY KEY, patient_id UUID NOT NULL, version BIGINT NOT NULL, payload JSONB NOT NULL,
 created_at TIMESTAMPTZ NOT NULL, published_at TIMESTAMPTZ, attempts INT NOT NULL DEFAULT 0,
 UNIQUE(patient_id,version)
);

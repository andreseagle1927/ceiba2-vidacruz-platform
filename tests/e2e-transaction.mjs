import { spawnSync } from 'node:child_process';

const project = process.env.CEIBA_E2E_PROJECT || 'ceiba2-e2e-transaction';
const compose = ['compose', '-p', project, '-f', 'tests/e2e-transaction.compose.yml'];
const triage = process.env.CEIBA_E2E_TRIAGE_URL || 'http://127.0.0.1:38080';
const assistant = process.env.CEIBA_E2E_ASSISTANT_URL || 'http://127.0.0.1:38081';
const receiver = process.env.CEIBA_E2E_RECEIVER_URL || 'http://127.0.0.1:38090';
const apiKey = 'ceiba-e2e-synthetic-key';
let passed = 0;
let currentStep = 'startup';
const failures = [];

function verify(label, condition, detail = '') {
  if (condition) {
    passed++;
    console.log(`PASS ${label}${detail ? ` — ${detail}` : ''}`);
  } else {
    failures.push(label);
    console.log(`FAIL ${label}${detail ? ` — ${detail}` : ''}`);
  }
}

async function call(base, path, { method = 'GET', body, correlationId = `ceiba-e2e-${crypto.randomUUID()}` } = {}) {
  const response = await fetch(base + path, {
    method,
    headers: {
      'X-API-Key': apiKey,
      'X-Correlation-ID': correlationId,
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' })
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(10000)
  });
  const text = await response.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch {}
  return { status: response.status, headers: response.headers, json, text };
}

async function waitFor(label, action, predicate, timeoutMs = 90000) {
  const end = Date.now() + timeoutMs;
  let last;
  while (Date.now() < end) {
    try {
      last = await action();
      if (predicate(last)) return last;
    } catch (error) {
      last = error?.name || 'request error';
    }
    await new Promise(resolve => setTimeout(resolve, 150));
  }
  throw new Error(`${label} timed out (${typeof last === 'string' ? last : last?.status ?? 'no response'})`);
}

function sql(query) {
  const result = spawnSync('docker', [...compose, 'exec', '-T', 'postgres', 'psql', '-U', 'triage', '-d', 'triage', '-At', '-c', query], {
    cwd: process.cwd(), encoding: 'utf8', timeout: 10000
  });
  if (result.status !== 0) throw new Error('PostgreSQL verification query failed');
  return result.stdout.trim();
}

function validId(value) { return typeof value === 'string' && /^[0-9a-f-]{36}$/i.test(value); }

async function counts() {
  const result = await call(assistant, '/asistente/estado-urgencias');
  if (result.status !== 200) throw new Error(`Assistant count endpoint HTTP ${result.status}`);
  return result.json;
}

async function run() {
  currentStep = 'service readiness';
  for (const [label, base, path] of [
    ['Triage ready', triage, '/actuator/health'],
    ['Assistant ready', assistant, '/actuator/health'],
    ['Alert receiver ready', receiver, '/health/ready']
  ]) {
    const health = await waitFor(label, () => fetch(base + path, { signal: AbortSignal.timeout(3000) }), r => r.status === 200);
    verify(label, health.status === 200);
  }

  currentStep = 'registration to counts';
  const correlationId = `ceiba-e2e-${crypto.randomUUID()}`;
  const first = await call(triage, '/triage/pacientes', {
    correlationId,
    method: 'POST', body: {
      nombreCompleto: 'E2E Synthetic Patient Alpha', edad: 40,
      frecuenciaCardiaca: 130, presionSistolica: 180, presionDiastolica: 110,
      spo2: 97, temperatura: 36.8, dolor: 8, gcs: 15, quejaPrincipal: 'Synthetic chest discomfort'
    }
  });
  verify('critical synthetic registration commits with 201', first.status === 201 && first.json?.nivel === 'CRITICO');
  verify('registration response echoes its correlation ID', first.headers.get('x-correlation-id') === correlationId);
  const firstId = first.json?.id;
  verify('registration returns a valid visit ID and version 1', validId(firstId) && first.json?.version === 1);
  if (!validId(firstId)) throw new Error('Registration did not return a valid visit ID');
  await waitFor('first Kafka-to-Redis count', counts, row => row.CRITICO === 1);
  verify('registration event reaches Assistant Redis projection', (await counts()).CRITICO === 1);

  currentStep = 'lifecycle and database transaction';
  const consult = await call(triage, `/triage/pacientes/${firstId}/estado`, { method: 'PATCH', body: { estado: 'EN_CONSULTA' } });
  verify('consult transition commits', consult.status === 200 && consult.json?.estado === 'EN_CONSULTA' && consult.json?.version === 2);
  await waitFor('count remains active during consultation', counts, row => row.CRITICO === 1);
  const discharge = await call(triage, `/triage/pacientes/${firstId}/estado`, { method: 'PATCH', body: { estado: 'ALTA' } });
  verify('discharge commits and preserves consultation timestamp', discharge.status === 200
    && discharge.json?.estado === 'ALTA' && discharge.json?.version === 3 && typeof discharge.json?.primeraConsulta === 'string');
  await waitFor('discharge decrements Redis count', counts, row => row.CRITICO === 0);
  const firstLedger = sql(`SELECT (SELECT count(*) FROM triage_audit WHERE patient_id='${firstId}') || ':' || (SELECT count(*) FROM triage_outbox WHERE patient_id='${firstId}' AND published_at IS NOT NULL) || ':' || (SELECT string_agg(payload->>'tipo', ',' ORDER BY version) FROM triage_outbox WHERE patient_id='${firstId}') || ':' || (SELECT payload->>'correlationId' FROM triage_outbox WHERE patient_id='${firstId}' AND version=1)`);
  verify('PostgreSQL audit and published outbox contain all lifecycle events and correlation', firstLedger === `3:3:paciente_registrado,paciente_en_consulta,paciente_alta:${correlationId}`, firstLedger);

  currentStep = 'SLA escalation to alert receiver';
  const second = await call(triage, '/triage/pacientes', {
    method: 'POST', body: {
      nombreCompleto: 'E2E Synthetic Patient Bravo', edad: 42,
      frecuenciaCardiaca: 132, presionSistolica: 181, presionDiastolica: 111,
      spo2: 96, temperatura: 36.7, dolor: 7, gcs: 15, quejaPrincipal: 'Synthetic escalation case'
    }
  });
  verify('second critical synthetic registration commits', second.status === 201 && second.json?.nivel === 'CRITICO');
  const secondId = second.json?.id;
  if (!validId(secondId)) throw new Error('Second registration did not return a valid visit ID');
  await waitFor('second active critical count', counts, row => row.CRITICO === 1);

  // Move only this synthetic row past its SLA deadline to exercise the real scheduler quickly.
  sql(`UPDATE triage_visit SET registered_at=NOW()-interval '6 minutes' WHERE id='${secondId}'`);
  const escalated = await waitFor('SLA state transition', () => call(triage, `/triage/pacientes/${secondId}`),
    result => result.status === 200 && result.json?.escalado === true);
  verify('scheduler escalates expired registered visit exactly once', escalated.json?.escalado === true && escalated.json?.version === 2);

  const alertList = await waitFor('Kafka escalation to alert receiver', () => call(receiver, '/alerts?limit=20'),
    result => result.status === 200 && Array.isArray(result.json) && result.json.length === 1);
  const alert = alertList.json?.[0];
  verify('alert receiver stores one authenticated escalation snapshot', alertList.status === 200
    && alert?.pacienteId === secondId && alert?.tipo === 'paciente_escalado' && alert?.escalado === true);
  verify('alert snapshot contains no synthetic patient name or complaint', alertList.status === 200
    && !alertList.text.includes('E2E Synthetic Patient Bravo') && !alertList.text.includes('Synthetic escalation case'));
  const escalationLedger = sql(`SELECT (SELECT count(*) FROM triage_audit WHERE patient_id='${secondId}') || ':' || (SELECT count(*) FROM triage_outbox WHERE patient_id='${secondId}' AND published_at IS NOT NULL) || ':' || (SELECT event_id::text FROM triage_outbox WHERE patient_id='${secondId}' AND payload->>'tipo'='paciente_escalado')`);
  verify('escalation audit/outbox is committed and published with the alert event ID', escalationLedger === `2:2:${alert?.eventId}`, escalationLedger);
  verify('escalated visit remains active in Redis until discharge', (await counts()).CRITICO === 1);

  currentStep = 'post-escalation discharge';
  const secondDischarge = await call(triage, `/triage/pacientes/${secondId}/estado`, { method: 'PATCH', body: { estado: 'ALTA' } });
  verify('escalated visit can be discharged', secondDischarge.status === 200 && secondDischarge.json?.estado === 'ALTA' && secondDischarge.json?.version === 3);
  await waitFor('escalated discharge decrements Redis count', counts, row => row.CRITICO === 0);
  const finalAlerts = await call(receiver, '/alerts?limit=20');
  verify('discharge does not duplicate or erase the escalation alert', finalAlerts.status === 200
    && finalAlerts.json?.length === 1 && finalAlerts.json[0].eventId === alert?.eventId);
  const finalLedger = sql(`SELECT count(*) || ':' || count(*) FILTER (WHERE published_at IS NOT NULL) FROM triage_outbox WHERE patient_id='${secondId}'`);
  verify('registration, escalation and discharge outbox records are all published', finalLedger === '3:3', finalLedger);
}

try {
  await run();
} catch (error) {
  failures.push(`${currentStep}: ${error?.message || error?.name || 'unexpected error'}`);
  console.error(`DEBUG FAILURE at ${currentStep}: ${error?.message || error?.name || 'unexpected error'}`);
}

console.log(`SUMMARY passed=${passed} failed=${failures.length}`);
if (failures.length) {
  for (const failure of failures) console.error(`FAILED: ${failure}`);
  process.exitCode = 1;
}

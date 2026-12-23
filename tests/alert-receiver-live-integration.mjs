import { spawnSync } from 'node:child_process';

const project = process.env.CEIBA_ALERT_TEST_PROJECT || 'ceiba2-alert-integration';
const compose = ['compose', '-p', project, '-f', 'tests/alert-receiver-integration.yml'];
const baseUrl = process.env.ALERT_TEST_URL || 'http://127.0.0.1:28090';
const apiKey = 'receiver-integration-test-key';
let passed = 0;
const failures = [];
const check = (label, ok) => {
  if (ok) { passed++; console.log(`PASS ${label}`); }
  else { failures.push(label); console.log(`FAIL ${label}`); }
};

async function request(path, { method = 'GET', key = apiKey, body, eventId, timeoutMs = 4000 } = {}) {
  const headers = {};
  if (key !== null) headers['X-API-Key'] = key;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (eventId) headers['Idempotency-Key'] = eventId;
  const response = await fetch(baseUrl + path, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(timeoutMs)
  });
  let json = null;
  try { json = await response.json(); } catch {}
  return { status: response.status, json };
}

async function waitForReady(expectedStatus, timeoutMs = 12000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const response = await request('/health/ready', { key: null });
      if (response.status === expectedStatus) return true;
    } catch {}
    await new Promise(resolve => setTimeout(resolve, 250));
  }
  return false;
}

function composeAction(action) {
  const result = spawnSync('docker', [...compose, action, 'redis'], {
    cwd: new URL('..', import.meta.url),
    encoding: 'utf8',
    timeout: 20000,
    stdio: 'ignore'
  });
  return result.status === 0;
}

try {
  check('receiver becomes ready against real Redis', await waitForReady(200));
  const unauth = await request('/alerts', { key: null });
  check('business route rejects missing API key', unauth.status === 401 && unauth.json?.error === 'UNAUTHORIZED');

  const eventId = crypto.randomUUID();
  const event = {
    schemaVersion: 1, eventId, pacienteId: crypto.randomUUID(), version: 2,
    tipo: 'paciente_escalado', nivel: 'CRITICO', estado: 'REGISTRADO', escalado: true,
    ocurridoEn: new Date().toISOString(), correlationId: 'alert-live-integration'
  };
  const first = await request('/alerts', { method: 'POST', body: event, eventId });
  const duplicate = await request('/alerts', { method: 'POST', body: event, eventId });
  check('first escalation is stored once (202)', first.status === 202 && first.json?.duplicate === false);
  check('duplicate event is idempotent (200)', duplicate.status === 200 && duplicate.json?.duplicate === true);
  const before = await request('/alerts?limit=10');
  check('stored alert is readable from Redis', before.status === 200 && before.json?.some(item => item.eventId === eventId));

  check('Redis can be stopped for isolated failure injection', composeAction('stop'));
  const downReady = await waitForReady(503);
  check('readiness reports Redis outage (503)', downReady);
  let storageUnavailable = false;
  let storageDetail = 'no response';
  try {
    const response = await request('/alerts', { timeoutMs: 1500 });
    storageUnavailable = response.status === 503 && response.json?.error === 'ALERT_STORE_UNAVAILABLE';
    storageDetail = `HTTP ${response.status}`;
  } catch (error) { storageDetail = error?.name || 'request error'; }
  check('alert listing maps Redis outage to 503', storageUnavailable);
  if (!storageUnavailable) console.log(`FINDING alert list during Redis outage: received ${storageDetail}, expected HTTP 503 promptly`);

  const started = composeAction('start');
  check('isolated Redis restarts', started);
  check('receiver recovers readiness after Redis restart', await waitForReady(200));
  const after = await request('/alerts?limit=10');
  check('AOF-backed Redis retains the alert through restart', after.status === 200 && after.json?.some(item => item.eventId === eventId));
} catch (error) {
  failures.push(`unexpected runner error (${error?.name || 'Error'})`);
  console.error(`FAIL integration runner stopped (${error?.name || 'Error'}).`);
} finally {
  if (!await waitForReady(200, 500)) composeAction('start');
}

console.log(`SUMMARY passed=${passed} failed=${failures.length}`);
if (failures.length) {
  for (const failure of failures) console.error(`FAILED CHECK: ${failure}`);
  process.exitCode = 1;
}

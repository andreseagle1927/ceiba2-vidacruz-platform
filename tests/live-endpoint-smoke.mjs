import fs from 'node:fs';
import { performance } from 'node:perf_hooks';

function readEnvFile(path) {
  try {
    return Object.fromEntries(fs.readFileSync(path, 'utf8').split(/\r?\n/)
      .map(line => line.trim())
      .filter(line => line && !line.startsWith('#') && line.includes('='))
      .map(line => {
        const index = line.indexOf('=');
        let value = line.slice(index + 1).trim();
        if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'"))) {
          value = value.slice(1, -1);
        }
        return [line.slice(0, index).trim(), value];
      }));
  } catch {
    return {};
  }
}

const localEnv = readEnvFile(new URL('../.env', import.meta.url));
const baseUrl = (process.env.CEIBA_BASE_URL || 'https://vidacruz.adrenocromo.com').replace(/\/$/, '');
const apiKey = process.env.APP_API_KEY || localEnv.APP_API_KEY;
if (!apiKey || apiKey === 'replace-with-a-random-api-key') {
  console.error('Live endpoint checks need APP_API_KEY in the environment or project .env.');
  process.exit(2);
}

const failures = [];
let passed = 0;
function verify(label, condition) {
  if (condition) {
    passed++;
    console.log(`PASS ${label}`);
  } else {
    failures.push(label);
    console.log(`FAIL ${label}`);
  }
}

async function request(path, { method = 'GET', key = apiKey, body, correlationId = 'endpoint-smoke-2026-12-23' } = {}) {
  const headers = {};
  if (key !== null) headers['X-API-Key'] = key;
  if (correlationId) headers['X-Correlation-ID'] = correlationId;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const started = performance.now();
  const response = await fetch(`${baseUrl}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(20000)
  });
  const elapsedMs = performance.now() - started;
  const text = await response.text();
  let json;
  try { json = text ? JSON.parse(text) : null; } catch { json = null; }
  return { response, text, json, elapsedMs };
}

const sentinel = 'POSTMAN-PRIVACY-CHECK-ONLY';
const unknownId = '00000000-0000-4000-8000-000000000099';

try {
  const requests = [
    ['Triage rejects missing key', '/triage/pacientes/' + unknownId, { key: null }],
    ['Assistant rejects wrong key', '/asistente/estado-urgencias', { key: 'invalid-endpoint-smoke-key' }]
  ];
  for (const [label, path, options] of requests) {
    const result = await request(path, options);
    verify(label, result.response.status === 401);
    verify(`${label}: no credential or body leak`, !result.text.includes(apiKey) && !result.text.includes('invalid-endpoint-smoke-key'));
  }

  const correlation = 'endpoint-smoke-safe-42';
  const counts = await request('/asistente/estado-urgencias', { correlationId: correlation });
  verify('Assistant urgency endpoint returns 200', counts.response.status === 200);
  verify('Assistant returns exactly five non-negative integer levels', counts.json !== null
    && Object.keys(counts.json).sort().join(',') === 'CRITICO,NO_URGENTE,NO_URGENTE_2,URGENTE,URGENTE_2'
    && Object.values(counts.json).every(value => Number.isInteger(value) && value >= 0));
  verify('Correlation ID is echoed', counts.response.headers.get('x-correlation-id') === correlation);

  const malformedId = await request('/triage/pacientes/not-a-uuid');
  verify('Malformed visit ID returns 400', malformedId.response.status === 400);
  const unknownVisit = await request(`/triage/pacientes/${unknownId}`);
  verify('Unknown valid visit ID returns 404', unknownVisit.response.status === 404);

  const invalidRegistration = await request('/triage/pacientes', {
    method: 'POST',
    body: {
      nombreCompleto: sentinel, edad: 40, frecuenciaCardiaca: 70,
      presionSistolica: 120, presionDiastolica: 80, spo2: 101,
      temperatura: 36.5, dolor: 2, gcs: 15, quejaPrincipal: sentinel
    }
  });
  verify('Out-of-range registration returns 400', invalidRegistration.response.status === 400
    && invalidRegistration.json?.codigo === 'CAMPO_INVALIDO');
  verify('Validation error does not echo synthetic private input', !invalidRegistration.text.includes(sentinel));

  const invalidTransition = await request(`/triage/pacientes/${unknownId}/estado`, {
    method: 'PATCH', body: { estado: 'NOT_A_STATE' }
  });
  verify('Unknown lifecycle state returns 400', invalidTransition.response.status === 400
    && invalidTransition.json?.codigo === 'CAMPO_INVALIDO');

  const blankQuestion = await request('/asistente/consulta', { method: 'POST', body: { pregunta: '  ' } });
  verify('Blank assistant question returns 400', blankQuestion.response.status === 400
    && blankQuestion.json?.codigo === 'CAMPO_INVALIDO');
  const unsupported = await request('/asistente/consulta', {
    method: 'POST', body: { pregunta: `¿Qué significa ${sentinel} en una consulta de autos?` }
  });
  verify('Unsupported assistant query abstains exactly', unsupported.response.status === 200
    && unsupported.json?.respuesta === 'No existe protocolo disponible'
    && Array.isArray(unsupported.json?.fuentes) && unsupported.json.fuentes.length === 0
    && Object.keys(unsupported.json).length === 2);
  verify('Assistant abstention contains no input echo or credential', !unsupported.text.includes(sentinel) && !unsupported.text.includes(apiKey));

  const invalidReport = await request('/triage/reportes/operacion?desde=2026-10-29T16%3A00%3A00Z&hasta=2026-10-29T14%3A00%3A00Z');
  verify('Reversed report interval returns 400', invalidReport.response.status === 400
    && invalidReport.json?.codigo === 'CAMPO_INVALIDO');
  const from = new Date(); from.setUTCMinutes(0, 0, 0);
  const to = new Date(from.getTime() + 60 * 60 * 1000);
  const report = await request(`/triage/reportes/operacion?desde=${encodeURIComponent(from.toISOString())}&hasta=${encodeURIComponent(to.toISOString())}`);
  verify('Valid operational report returns ordered hourly contract', report.response.status === 200 && Array.isArray(report.json)
    && report.json.every(row => typeof row.hora === 'string' && Number.isInteger(row.total)
      && row.porNivel && Object.keys(row.porNivel).sort().join(',') === 'CRITICO,NO_URGENTE,NO_URGENTE_2,URGENTE,URGENTE_2'
      && Object.hasOwn(row, 'esperaPromedioMinutos') && Object.hasOwn(row, 'p95Minutos'))
    && report.json.every((row, index) => index === 0 || Date.parse(report.json[index - 1].hora) < Date.parse(row.hora)));

  const latency = [];
  const concurrency = 5;
  const total = 25;
  let cursor = 0;
  await Promise.all(Array.from({ length: concurrency }, async () => {
    while (cursor < total) {
      const index = cursor++;
      const result = await request('/asistente/estado-urgencias', { correlationId: `endpoint-smoke-load-${index}` });
      latency.push(result.elapsedMs);
      if (result.response.status !== 200) failures.push(`Concurrent read ${index} returned HTTP ${result.response.status}`);
    }
  }));
  latency.sort((a, b) => a - b);
  const p50 = Math.round(latency[Math.floor((latency.length - 1) * 0.50)]);
  const p95 = Math.round(latency[Math.floor((latency.length - 1) * 0.95)]);
  passed++;
  console.log(`PASS bounded read burst: ${total} GETs, concurrency=${concurrency}, all HTTP 200; p50=${p50}ms p95=${p95}ms`);
} catch (error) {
  failures.push(`Unexpected test runner error (${error?.name || 'Error'})`);
  console.error(`FAIL endpoint test runner stopped (${error?.name || 'Error'}): ${error?.message || 'no message'}`);
}

console.log(`SUMMARY passed=${passed} failed=${failures.length}`);
if (failures.length) {
  for (const failure of failures) console.error(`FAILED CHECK: ${failure}`);
  process.exitCode = 1;
}

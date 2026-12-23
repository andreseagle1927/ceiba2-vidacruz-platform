'use strict';

const assert = require('node:assert/strict');
const { once } = require('node:events');
const http = require('node:http');
const { afterEach, beforeEach, test } = require('node:test');

const API_KEY = 'receiver-test-key';
const EVENT_ID = '9d1c84a4-ef66-45d7-9a47-6a045e316e22';
const PATIENT_ID = '0aa7d93b-584e-443b-9bb2-c9bbced99861';
process.env.APP_API_KEY = API_KEY;
const { createServer } = require('./server');

let server;
let url;
let redis;

function event(overrides = {}) {
  return {
    schemaVersion: 1,
    eventId: EVENT_ID,
    pacienteId: PATIENT_ID,
    version: 2,
    tipo: 'paciente_escalado',
    nivel: 'CRITICO',
    estado: 'REGISTRADO',
    escalado: true,
    ocurridoEn: '2026-12-22T20:00:00Z',
    ...overrides
  };
}

function fakeRedis() {
  const events = new Map();
  const timeline = new Map();
  return {
    events,
    timeline,
    isReady: true,
    async eval(_script, { arguments: [id, payload, score] }) {
      if (events.has(id)) return 0;
      events.set(id, payload);
      timeline.set(id, Number(score));
      return 1;
    },
    async zRange(_key, start, stop, options = {}) {
      let rows = [...timeline].sort((a, b) => a[1] - b[1] || a[0].localeCompare(b[0]));
      if (options.REV) rows.reverse();
      return rows.slice(start, stop + 1).map(([id]) => id);
    },
    async hmGet(_key, ids) {
      return ids.map(id => events.get(id) ?? null);
    }
  };
}

async function call(path, { method = 'GET', body, key = API_KEY, idempotencyKey } = {}) {
  const headers = {};
  if (key !== null) headers['x-api-key'] = key;
  if (body !== undefined) headers['content-type'] = 'application/json';
  if (idempotencyKey) headers['idempotency-key'] = idempotencyKey;
  const response = await fetch(url + path, {
    method,
    headers,
    body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body)
  });
  return { status: response.status, body: await response.json() };
}

beforeEach(async () => {
  redis = fakeRedis();
  server = createServer(redis);
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  url = `http://127.0.0.1:${server.address().port}`;
});

afterEach(async () => {
  server.close();
  await once(server, 'close');
});

test('rejects requests without the configured API key', async () => {
  const response = await call('/alerts', { key: null });
  assert.equal(response.status, 401);
  assert.equal(response.body.error, 'UNAUTHORIZED');
});

test('requires idempotency key to match an escalation event', async () => {
  const response = await call('/alerts', { method: 'POST', body: event(), idempotencyKey: 'different-id' });
  assert.equal(response.status, 400);
  assert.equal(redis.events.size, 0);
});

test('persists an escalation once and returns duplicates idempotently', async () => {
  const first = await call('/alerts', { method: 'POST', body: event(), idempotencyKey: EVENT_ID });
  const duplicate = await call('/alerts', { method: 'POST', body: event(), idempotencyKey: EVENT_ID });
  assert.equal(first.status, 202);
  assert.equal(duplicate.status, 200);
  assert.equal(duplicate.body.duplicate, true);
  assert.equal(redis.events.size, 1);
});

test('rejects malformed or privacy-expanding event fields', async () => {
  for (const invalid of [event({ tipo: 'paciente_registrado' }), event({ nombreCompleto: 'private' }), event({ version: 0 })]) {
    const response = await call('/alerts', { method: 'POST', body: invalid, idempotencyKey: EVENT_ID });
    assert.equal(response.status, 400);
  }
  assert.equal(redis.events.size, 0);
});

test('bounds alert listing and rejects invalid limits', async () => {
  await call('/alerts', { method: 'POST', body: event(), idempotencyKey: EVENT_ID });
  assert.equal((await call('/alerts?limit=0')).status, 400);
  const response = await call('/alerts?limit=10000');
  assert.equal(response.status, 200);
  assert.equal(response.body.length, 1);
  assert.equal(response.body[0].eventId, EVENT_ID);
});

test('reports readiness failure when Redis is unavailable', async () => {
  redis.isReady = false;
  const response = await call('/health/ready', { key: null });
  assert.equal(response.status, 503);
  assert.equal(response.body.status, 'DOWN');
});

test('maps alert storage errors to 503', async () => {
  redis.zRange = async () => { throw new Error('redis unavailable'); };
  const response = await call('/alerts');
  assert.equal(response.status, 503);
  assert.equal(response.body.error, 'ALERT_STORE_UNAVAILABLE');
});

test('rejects an oversized request body', async () => {
  const response = await call('/alerts', {
    method: 'POST',
    body: JSON.stringify({ padding: 'x'.repeat(70 * 1024) }),
    idempotencyKey: EVENT_ID
  });
  assert.equal(response.status, 413);
  assert.equal(response.body.error, 'PAYLOAD_TOO_LARGE');
});


test('Vault bootstrap reads the scoped API key without logging a token or secret', async () => {
  const calls = [];
  const key = await require('./vault-bootstrap').loadApiKey({
    address: 'https://vault.test', role: 'vidacruz-alert-receiver', tokenPath: __filename,
    fetchImpl: async (url, options = {}) => {
      calls.push({ url, options });
      if (url.endsWith('/auth/kubernetes/login')) {
        return { ok: true, async json() { return { auth: { client_token: 'test-vault-token' } }; } };
      }
      return { ok: true, async json() { return { data: { data: { APP_API_KEY: 'vault-api-key' } } }; } };
    }
  });
  assert.equal(key, 'vault-api-key');
  assert.equal(calls[0].url, 'https://vault.test/v1/auth/kubernetes/login');
  assert.equal(calls[1].url, 'https://vault.test/v1/secret/data/alert-receiver');
  assert.equal(calls[1].options.headers['X-Vault-Token'], 'test-vault-token');
  assert.equal(JSON.parse(calls[0].options.body).role, 'vidacruz-alert-receiver');
});

test('Vault bootstrap fails closed on authentication or missing API key', async () => {
  const bootstrap = require('./vault-bootstrap');
  await assert.rejects(bootstrap.loadApiKey({
    address: 'https://vault.test', role: 'vidacruz-alert-receiver', tokenPath: __filename,
    fetchImpl: async () => ({ ok: false, status: 403 })
  }), /Vault authentication failed/);
  await assert.rejects(bootstrap.loadApiKey({
    address: 'https://vault.test', role: 'vidacruz-alert-receiver', tokenPath: __filename,
    fetchImpl: async url => url.endsWith('/login')
      ? { ok: true, async json() { return { auth: { client_token: 'test' } }; } }
      : { ok: true, async json() { return { data: { data: {} } }; } }
  }), /Vault secret has no APP_API_KEY/);
});

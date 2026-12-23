'use strict';

const crypto = require('node:crypto');
const http = require('node:http');
const { createClient } = require('redis');

const API_KEY = process.env.APP_API_KEY || '';
const REDIS_URL = process.env.REDIS_URL || 'redis://127.0.0.1:6379';
const MAX_BODY_BYTES = 64 * 1024;
const MAX_ALERTS_PER_PAGE = 100;
const EVENTS_KEY = 'vidacruz:alerts:events';
const TIMELINE_KEY = 'vidacruz:alerts:timeline';
const ALLOWED_EVENT_FIELDS = new Set([
  'schemaVersion', 'eventId', 'pacienteId', 'version', 'tipo', 'nivel', 'estado', 'escalado', 'ocurridoEn', 'correlationId'
]);
const LEVELS = new Set(['CRITICO', 'URGENTE', 'URGENTE_2', 'NO_URGENTE', 'NO_URGENTE_2']);

const INSERT_ALERT = `
local inserted = redis.call('HSETNX', KEYS[1], ARGV[1], ARGV[2])
if inserted == 1 then
  redis.call('ZADD', KEYS[2], ARGV[3], ARGV[1])
end
return inserted
`;

function authorized(request) {
  const provided = Buffer.from(request.headers['x-api-key'] || '');
  const expected = Buffer.from(API_KEY);
  return expected.length > 0 && provided.length === expected.length && crypto.timingSafeEqual(provided, expected);
}

function send(response, status, body) {
  const payload = body === undefined ? '' : JSON.stringify(body);
  response.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(payload),
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff'
  });
  response.end(payload);
}

async function readBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) {
      const error = new Error('Request body too large');
      error.statusCode = 413;
      throw error;
    }
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString('utf8');
}

function validAlert(event) {
  return event && typeof event === 'object' &&
    Object.keys(event).every(field => ALLOWED_EVENT_FIELDS.has(field)) && event.schemaVersion === 1 &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(event.eventId || '') &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(event.pacienteId || '') &&
    event.tipo === 'paciente_escalado' && Number.isSafeInteger(event.version) && event.version > 0 &&
    LEVELS.has(event.nivel) && event.estado === 'REGISTRADO' && event.escalado === true &&
    Number.isFinite(Date.parse(event.ocurridoEn)) &&
    (event.correlationId === undefined || typeof event.correlationId === 'string');
}

function createServer(redis) {
  return http.createServer(async (request, response) => {
    const url = new URL(request.url, 'http://localhost');

    if (request.method === 'GET' && url.pathname === '/health/live') {
      return send(response, 200, { status: 'UP' });
    }
    if (request.method === 'GET' && url.pathname === '/health/ready') {
      return send(response, redis.isReady ? 200 : 503, { status: redis.isReady ? 'UP' : 'DOWN' });
    }
    if (!authorized(request)) {
      return send(response, 401, { error: 'UNAUTHORIZED' });
    }

    if (request.method === 'POST' && url.pathname === '/alerts') {
      try {
        const event = JSON.parse(await readBody(request));
        const idempotencyKey = request.headers['idempotency-key'];
        if (!validAlert(event) || idempotencyKey !== event.eventId) {
          return send(response, 400, { error: 'INVALID_ALERT' });
        }
        const inserted = await redis.eval(INSERT_ALERT, {
          keys: [EVENTS_KEY, TIMELINE_KEY],
          arguments: [event.eventId, JSON.stringify(event), String(Date.parse(event.ocurridoEn))]
        });
        return send(response, inserted === 1 ? 202 : 200, { accepted: true, duplicate: inserted !== 1, eventId: event.eventId });
      } catch (error) {
        return send(response, error.statusCode || 400, { error: error.statusCode === 413 ? 'PAYLOAD_TOO_LARGE' : 'INVALID_ALERT' });
      }
    }

    if (request.method === 'GET' && url.pathname === '/alerts') {
      const requested = Number.parseInt(url.searchParams.get('limit') || '50', 10);
      if (!Number.isInteger(requested) || requested < 1) {
        return send(response, 400, { error: 'INVALID_LIMIT' });
      }
      const limit = Math.min(requested, MAX_ALERTS_PER_PAGE);
      try {
        const ids = await redis.zRange(TIMELINE_KEY, 0, limit - 1, { REV: true });
        const values = ids.length ? await redis.hmGet(EVENTS_KEY, ids) : [];
        return send(response, 200, values.filter(Boolean).map(value => JSON.parse(value)));
      } catch {
        return send(response, 503, { error: 'ALERT_STORE_UNAVAILABLE' });
      }
    }

    return send(response, 404, { error: 'NOT_FOUND' });
  });
}

async function start() {
  if (!API_KEY) {
    throw new Error('APP_API_KEY is required');
  }
  const redis = createClient({ url: REDIS_URL, disableOfflineQueue: true });
  redis.on('error', error => console.error(`Redis client error: ${error.code || error.name}`));
  await redis.connect();
  const server = createServer(redis);
  server.listen(Number(process.env.PORT || 8090), '0.0.0.0');
  const stop = async () => {
    server.close();
    if (redis.isOpen) await redis.quit();
  };
  process.once('SIGTERM', stop);
  process.once('SIGINT', stop);
}

if (require.main === module) {
  start().catch(error => {
    console.error(`Alert receiver failed to start: ${error.code || error.name}`);
    process.exitCode = 1;
  });
}

module.exports = { createServer, start, validAlert };

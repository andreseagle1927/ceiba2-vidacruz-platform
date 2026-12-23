'use strict';

const fs = require('node:fs/promises');

const TOKEN_PATH = process.env.VAULT_JWT_PATH || '/var/run/secrets/kubernetes.io/serviceaccount/token';
const SECRET_PATH = process.env.VAULT_SECRET_PATH || 'alert-receiver';

async function loadApiKey({ fetchImpl = fetch, address = process.env.VAULT_ADDR, role = process.env.VAULT_ROLE, tokenPath = TOKEN_PATH } = {}) {
  if (!address || !role) throw new Error('Vault address and role are required');
  const jwt = (await fs.readFile(tokenPath, 'utf8')).trim();
  const loginResponse = await fetchImpl(`${address}/v1/auth/kubernetes/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ role, jwt })
  });
  if (!loginResponse.ok) throw new Error(`Vault authentication failed (${loginResponse.status})`);
  const login = await loginResponse.json();
  const clientToken = login.auth && login.auth.client_token;
  if (!clientToken) throw new Error('Vault authentication returned no client token');

  const secretResponse = await fetchImpl(`${address}/v1/secret/data/${SECRET_PATH}`, {
    headers: { 'X-Vault-Token': clientToken }
  });
  if (!secretResponse.ok) throw new Error(`Vault secret read failed (${secretResponse.status})`);
  const result = await secretResponse.json();
  const apiKey = result.data && result.data.data && result.data.data.APP_API_KEY;
  if (typeof apiKey !== 'string' || apiKey.length === 0) throw new Error('Vault secret has no APP_API_KEY');
  return apiKey;
}

async function start() {
  if (process.env.VAULT_ADDR) process.env.APP_API_KEY = await loadApiKey();
  await require('./server').start();
}

if (require.main === module) {
  start().catch(error => {
    console.error(`Alert receiver failed to start: ${error.code || (error.cause && error.cause.code) || error.name}`);
    process.exitCode = 1;
  });
}

module.exports = { loadApiKey };

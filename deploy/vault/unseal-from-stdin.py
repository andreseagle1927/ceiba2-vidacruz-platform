#!/usr/bin/env python3
"""Unseal Vault using a key supplied only through stdin; never echo the key."""
import json
import ssl
import sys
import urllib.request

key = sys.stdin.readline().strip()
if not key:
    raise SystemExit("missing unseal key on stdin")
request = urllib.request.Request(
    "https://localhost:18200/v1/sys/unseal",
    data=json.dumps({"key": key}).encode(),
    method="PUT",
    headers={"Content-Type": "application/json"},
)
context = ssl.create_default_context(cafile="/etc/vidacruz-vault/vault.crt")
with urllib.request.urlopen(request, context=context, timeout=10) as response:
    result = json.loads(response.read())
print(f"Vault unseal progress: {result.get('progress', 0)}/{result.get('t', 0)}")

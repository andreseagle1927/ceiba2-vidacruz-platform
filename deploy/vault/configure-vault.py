#!/usr/bin/env python3
"""Configure Vault and migrate the existing Kubernetes Secret without printing values."""
from __future__ import annotations

import base64
import json
import os
import ssl
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

API = os.environ.get("VAULT_BOOTSTRAP_URL", "https://localhost:18200").rstrip("/")
CA_FILE = Path(os.environ.get("VAULT_BOOTSTRAP_CA", "/etc/vidacruz-vault/vault.crt"))
KUBECTL = ["/snap/k8s/current/bin/kubectl", "--kubeconfig=/etc/kubernetes/admin.conf"]
CONTEXTS = {
    "vidacruz-triage": {"service_account": "vidacruz-triage", "policy": "vidacruz-triage", "policy_file": "triage-read.hcl"},
    "vidacruz-assistant": {"service_account": "vidacruz-assistant", "policy": "vidacruz-assistant", "policy_file": "assistant-read.hcl"},
    "vidacruz-alert-receiver": {"service_account": "vidacruz-alert-receiver", "policy": "vidacruz-alert-receiver", "policy_file": "alert-receiver-read.hcl"},
    "vidacruz-postgres": {"service_account": "vidacruz-postgres", "policy": "vidacruz-postgres", "policy_file": "postgres-read.hcl"},
}

context = ssl.create_default_context(cafile=str(CA_FILE))
init = json.load(sys.stdin)
root_token = init["root_token"]


def request(method: str, path: str, body: dict | None = None, *, allow=(200, 204)) -> tuple[int, dict]:
    payload = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(
        API + "/v1/" + path.lstrip("/"),
        data=payload,
        method=method,
        headers={"X-Vault-Token": root_token, "Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, context=context, timeout=10) as response:
            raw = response.read()
            result = json.loads(raw) if raw else {}
            status = response.status
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            result = json.loads(raw)
        except Exception:
            result = {}
        status = error.code
    if status not in allow:
        raise RuntimeError(f"Vault request {method} {path} failed with HTTP {status}")
    return status, result


def source_secret() -> dict[str, str]:
    result = subprocess.run(
        KUBECTL + ["-n", "vidacruz", "get", "secret", "vidacruz-secrets", "-o", "json"],
        check=True, capture_output=True, text=True,
    )
    values = json.loads(result.stdout).get("data", {})
    return {name: base64.b64decode(value).decode("utf-8") for name, value in values.items()}


def put_if_missing(path: str, values: dict[str, str]) -> None:
    try:
        _, current = request("GET", f"secret/data/{path}")
    except RuntimeError as error:
        if "HTTP 404" not in str(error):
            raise
        request("POST", f"secret/data/{path}", {"data": values})
        print(f"created KV record {path}")
        return
    existing = current.get("data", {}).get("data", {})
    if existing != values:
        raise RuntimeError(f"KV record {path} already exists and differs; refusing to overwrite")
    print(f"verified KV record {path}")


def main() -> None:
    if "--revoke-bootstrap-token" in sys.argv:
        request("POST", "auth/token/revoke-self", {})
        print("revoked initial Vault root token")
        return
    values = source_secret()
    for key in ("APP_API_KEY", "DB_PASSWORD", "LLM_API_KEY", "LLM_BASE_URL", "LLM_MODEL", "LLM_ENABLED"):
        if key not in values:
            raise RuntimeError(f"source Kubernetes Secret is missing required key {key}")

    _, mounts = request("GET", "sys/mounts")
    if "secret/" not in mounts:
        request("POST", "sys/mounts/secret", {"type": "kv", "options": {"version": "2"}})
        print("enabled KV v2 secret engine")
    _, methods = request("GET", "sys/auth")
    if "kubernetes/" not in methods:
        request("POST", "sys/auth/kubernetes", {"type": "kubernetes", "description": "VidaCruz Kubernetes service accounts"})
        print("enabled Kubernetes authentication")

    api_ca = subprocess.run(
        KUBECTL + ["-n", "vault", "exec", "vault-0", "--", "cat", "/var/run/secrets/kubernetes.io/serviceaccount/ca.crt"],
        check=True, capture_output=True, text=True,
    ).stdout
    request("POST", "auth/kubernetes/config", {
        "kubernetes_host": "https://kubernetes.default.svc:443",
        "kubernetes_ca_cert": api_ca,
    })

    records = {
        "triage-service": {"APP_API_KEY": values["APP_API_KEY"], "DB_PASSWORD": values["DB_PASSWORD"]},
        "assistant-service": {key: values[key] for key in (
            "APP_API_KEY", "LLM_API_KEY", "LLM_BASE_URL", "LLM_MODEL", "LLM_ENABLED")},
        "alert-receiver": {"APP_API_KEY": values["APP_API_KEY"]},
    }
    for app, secret in records.items():
        put_if_missing(app, secret)

    for role, identity in CONTEXTS.items():
        policy_file = Path("deploy/vault") / identity["policy_file"]
        policy_name = identity["policy"]
        request("PUT", f"sys/policies/acl/{policy_name}", {"policy": policy_file.read_text(encoding="utf-8")})
        request("POST", f"auth/kubernetes/role/{role}", {
            "bound_service_account_names": [identity["service_account"]],
            "bound_service_account_namespaces": ["vidacruz"],
            "policies": [policy_name],
            "token_ttl": "15m",
            "token_max_ttl": "1h",
            "token_type": "service",
        })
    print("configured four scoped Kubernetes roles and policies")

    _, audits = request("GET", "sys/audit")
    if "file/" not in audits:
        request("POST", "sys/audit/file", {
            "type": "file",
            "options": {"file_path": "/vault/audit/vault_audit.log", "mode": "0600"},
        })
        print("enabled persistent file audit device")

    for app, secret in records.items():
        _, stored = request("GET", f"secret/data/{app}")
        if stored.get("data", {}).get("data") != secret:
            raise RuntimeError(f"post-write verification failed for {app}")
    print("verified all migrated records in Vault; values were not displayed")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"Vault bootstrap failed: {type(error).__name__}", file=sys.stderr)
        sys.exit(1)

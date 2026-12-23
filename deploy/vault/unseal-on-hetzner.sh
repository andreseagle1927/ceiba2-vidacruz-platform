#!/usr/bin/env bash
set -euo pipefail
KUBECTL=(sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf)
"${KUBECTL[@]}" -n vault port-forward --address=127.0.0.1 pod/vault-0 18200:8200 >/dev/null 2>&1 </dev/null &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for _ in $(seq 1 40); do
  if curl --silent --cacert /etc/vidacruz-vault/vault.crt https://localhost:18200/v1/sys/health >/dev/null; then break; fi
  sleep 1
done
python3 deploy/vault/unseal-from-stdin.py

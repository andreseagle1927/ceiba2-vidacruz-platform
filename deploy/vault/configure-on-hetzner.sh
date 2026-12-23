#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
KUBECTL=(/snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf)
"${KUBECTL[@]}" -n vault port-forward --address=127.0.0.1 pod/vault-0 18200:8200 >/dev/null 2>&1 </dev/null &
port_forward_pid=$!
trap 'kill "$port_forward_pid" 2>/dev/null || true' EXIT
for _ in $(seq 1 50); do
  if curl --silent --fail --cacert /etc/vidacruz-vault/vault.crt \
      https://localhost:18200/v1/sys/health >/dev/null; then
    break
  fi
  sleep 1
done
curl --silent --fail --cacert /etc/vidacruz-vault/vault.crt \
  https://localhost:18200/v1/sys/health >/dev/null
python3 deploy/vault/configure-vault.py "$@"

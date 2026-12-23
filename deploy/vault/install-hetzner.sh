#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
KUBECTL=(sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf)
HELM=(sudo -n /usr/local/bin/helm --kubeconfig=/etc/kubernetes/admin.conf)
bootstrap_dir=/run/vidacruz-vault-bootstrap

if "${KUBECTL[@]}" get namespace vault >/dev/null 2>&1; then
  echo 'Vault namespace already exists; refusing to replace bootstrap TLS material.' >&2
  exit 1
fi

sudo -n install -d -m 700 "$bootstrap_dir"
sudo -n openssl req -x509 -newkey rsa:3072 -nodes -days 825 \
  -subj '/CN=VidaCruz Vault internal service' \
  -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1,DNS:vault.vault.svc,DNS:vault.vault.svc.cluster.local,DNS:vault-active.vault.svc,DNS:vault-active.vault.svc.cluster.local,DNS:vault-0.vault-internal.vault.svc' \
  -addext 'keyUsage=critical,digitalSignature,keyEncipherment' \
  -addext 'extendedKeyUsage=serverAuth' \
  -addext 'basicConstraints=critical,CA:FALSE' \
  -keyout "$bootstrap_dir/tls.key" -out "$bootstrap_dir/tls.crt" >/dev/null 2>&1

sudo -n install -d -m 0750 /etc/vidacruz-vault
sudo -n install -m 0644 "$bootstrap_dir/tls.crt" /etc/vidacruz-vault/vault.crt
"${KUBECTL[@]}" create namespace vault
"${KUBECTL[@]}" -n vault create secret tls vault-server-tls \
  --cert="$bootstrap_dir/tls.crt" --key="$bootstrap_dir/tls.key"
"${KUBECTL[@]}" apply -f deploy/vault/rbac.yaml
"${HELM[@]}" repo add hashicorp https://helm.releases.hashicorp.com
"${HELM[@]}" repo update hashicorp
"${HELM[@]}" upgrade --install vault hashicorp/vault \
  --namespace vault --version 0.34.1 \
  --values deploy/vault/values-hetzner.yaml --dry-run >/dev/null
"${HELM[@]}" upgrade --install vault hashicorp/vault \
  --namespace vault --version 0.34.1 \
  --values deploy/vault/values-hetzner.yaml --timeout 5m
"${KUBECTL[@]}" -n vault wait --for=create pod/vault-0 --timeout=120s
"${KUBECTL[@]}" -n vault get pods,pvc,services -o wide

#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
if [[ ! -f .env ]]; then echo 'Missing .env with LLM_API_KEY and APP_API_KEY.' >&2; exit 1; fi
KUBECTL=(sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf)
CTR=(sudo -n /snap/k8s/current/bin/ctr --address=/var/snap/k8s/common/containerd/k8s-containerd/run/containerd/containerd.sock -n k8s.io)
sudo -n docker compose build triage assistant alert-receiver
for image in ceiba2-triage:latest ceiba2-assistant:latest ceiba2-alert-receiver:latest; do
  image_file=$(mktemp)
  sudo -n docker save "$image" -o "$image_file"
  "${CTR[@]}" images import "$image_file"
  sudo -n rm -f "$image_file"
done
"${KUBECTL[@]}" apply -f deploy/k8s/namespace.yaml
secret_env=$(mktemp)
trap 'rm -f "$secret_env"' EXIT
awk -F= '$1 ~ /^(LLM_API_KEY|LLM_BASE_URL|LLM_MODEL)$/ {print}' .env > "$secret_env"
app_key=$(awk -F= '$1=="APP_API_KEY" {sub(/^[^=]*=/,""); print; exit}' .env)
db_password=$(awk -F= '$1=="DB_PASSWORD" {sub(/^[^=]*=/,""); print; exit}' .env)
if [[ -z "$app_key" || -z "$db_password" ]]; then echo 'APP_API_KEY and DB_PASSWORD are required in .env.' >&2; exit 1; fi
"${KUBECTL[@]}" -n vidacruz create secret generic vidacruz-secrets \
  --from-env-file="$secret_env" --from-literal="APP_API_KEY=$app_key" --from-literal="DB_PASSWORD=$db_password" \
  --dry-run=client -o yaml | "${KUBECTL[@]}" apply -f -
"${KUBECTL[@]}" apply -f deploy/k8s/platform.yaml
"${KUBECTL[@]}" apply -f deploy/k8s/apps.yaml
for resource in statefulset/postgres statefulset/kafka deployment/redis deployment/alert-receiver deployment/triage deployment/assistant; do
  "${KUBECTL[@]}" -n vidacruz rollout status "$resource" --timeout=240s
done
"${KUBECTL[@]}" -n vidacruz get pods,services -o wide

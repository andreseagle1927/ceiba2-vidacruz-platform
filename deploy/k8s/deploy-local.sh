#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
if ! command -v kubectl >/dev/null || ! command -v kind >/dev/null; then
  echo 'Install kubectl and kind first.' >&2
  exit 1
fi
if [[ ! -f .env ]]; then
  echo 'Create .env from .env.example and set LLM_API_KEY.' >&2
  exit 1
fi
if ! kind get clusters | grep -qx ceiba2; then
  kind create cluster --name ceiba2 --wait 120s
fi
docker compose build triage assistant alert-receiver
kind load docker-image ceiba2-triage:latest ceiba2-assistant:latest ceiba2-alert-receiver:latest --name ceiba2
kubectl apply -f deploy/k8s/namespace.yaml
secret_env=$(mktemp)
trap 'rm -f "$secret_env"' EXIT
awk -F= '$1 ~ /^(LLM_API_KEY|LLM_BASE_URL|LLM_MODEL)$/ {print}' .env > "$secret_env"
kubectl -n vidacruz create secret generic vidacruz-secrets \
  --from-env-file="$secret_env" \
  --from-literal="APP_API_KEY=${APP_API_KEY:-local-dev-key}" \
  --from-literal="DB_PASSWORD=${DB_PASSWORD:-triage}" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f deploy/k8s/platform.yaml
kubectl apply -f deploy/k8s/apps.yaml
kubectl -n vidacruz rollout status statefulset/postgres --timeout=180s
kubectl -n vidacruz rollout status statefulset/kafka --timeout=180s
kubectl -n vidacruz rollout status deployment/redis --timeout=120s
kubectl -n vidacruz rollout status deployment/alert-receiver --timeout=120s
kubectl -n vidacruz rollout status deployment/triage --timeout=180s
kubectl -n vidacruz rollout status deployment/assistant --timeout=180s
kubectl -n vidacruz get pods,services

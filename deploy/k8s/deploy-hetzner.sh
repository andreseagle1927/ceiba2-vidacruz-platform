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
"${KUBECTL[@]}" -n vidacruz create secret generic vidacruz-secrets --from-env-file=.env --dry-run=client -o yaml | "${KUBECTL[@]}" apply -f -
"${KUBECTL[@]}" apply -f deploy/k8s/platform.yaml
"${KUBECTL[@]}" apply -f deploy/k8s/apps.yaml
# Image tags are intentionally stable for the single-node import workflow. Force
# new pods after the images are loaded so Kubernetes does not keep old containers.
"${KUBECTL[@]}" -n vidacruz rollout restart deployment/alert-receiver deployment/triage deployment/assistant
for resource in statefulset/postgres statefulset/kafka statefulset/redis deployment/alert-receiver deployment/triage deployment/assistant; do
  "${KUBECTL[@]}" -n vidacruz rollout status "$resource" --timeout=240s
done
"${KUBECTL[@]}" -n vidacruz get pods,services -o wide

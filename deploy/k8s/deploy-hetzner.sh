#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
KUBECTL=(sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf)
CTR=(sudo -n /snap/k8s/current/bin/ctr --address=/var/snap/k8s/common/containerd/k8s-containerd/run/containerd/containerd.sock -n k8s.io)
sudo -n docker build -t ceiba2-triage:latest -f triage-service/Dockerfile .
sudo -n docker build -t ceiba2-assistant:latest -f assistant-service/Dockerfile .
sudo -n docker build -t ceiba2-alert-receiver:latest -f alert-receiver/Dockerfile alert-receiver
for image in ceiba2-triage:latest ceiba2-assistant:latest ceiba2-alert-receiver:latest; do
  image_file=$(mktemp)
  sudo -n docker save "$image" -o "$image_file"
  "${CTR[@]}" images import "$image_file"
  sudo -n rm -f "$image_file"
done
"${KUBECTL[@]}" apply -f deploy/k8s/namespace.yaml
"${KUBECTL[@]}" apply -f deploy/k8s/platform.yaml
"${KUBECTL[@]}" apply -f deploy/k8s/apps.yaml
# Image tags are intentionally stable for the single-node import workflow. Force
# new pods after the images are loaded so Kubernetes does not keep old containers.
"${KUBECTL[@]}" -n vidacruz rollout restart deployment/alert-receiver deployment/triage deployment/assistant
for resource in statefulset/postgres statefulset/kafka statefulset/redis deployment/alert-receiver deployment/triage deployment/assistant; do
  "${KUBECTL[@]}" -n vidacruz rollout status "$resource" --timeout=240s
done
"${KUBECTL[@]}" -n vidacruz get pods,services -o wide

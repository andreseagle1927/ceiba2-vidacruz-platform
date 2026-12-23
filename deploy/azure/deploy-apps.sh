#!/usr/bin/env bash
set -euo pipefail
umask 077

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
terraform_dir="$repo_root/deploy/azure/terraform"
cd "$repo_root"

for command_name in az docker kubectl terraform; do
  command -v "$command_name" >/dev/null || { echo "Missing required command: $command_name" >&2; exit 1; }
done
[[ -f .env ]] || { echo 'Missing .env with deployment values; keep it private and out of Git.' >&2; exit 1; }

subscription_id=$(terraform -chdir="$terraform_dir" output -raw subscription_id)
resource_group=$(terraform -chdir="$terraform_dir" output -raw resource_group_name)
cluster_name=$(terraform -chdir="$terraform_dir" output -raw aks_cluster_name)
registry=$(terraform -chdir="$terraform_dir" output -raw acr_login_server)
registry_name=$(terraform -chdir="$terraform_dir" output -raw acr_name)
active_subscription=$(az account show --query id --output tsv)
[[ "$active_subscription" == "$subscription_id" ]] || {
  echo "Active Azure subscription $active_subscription does not match Terraform subscription $subscription_id." >&2
  exit 1
}

image_tag=${IMAGE_TAG:-"build-$(git rev-parse --short HEAD 2>/dev/null || date -u +%Y%m%d%H%M%S)"}
az aks get-credentials --resource-group "$resource_group" --name "$cluster_name" --overwrite-existing
az acr login --name "$registry_name"
docker compose build triage assistant alert-receiver

for app in triage assistant alert-receiver; do
  docker tag "ceiba2-${app}:latest" "$registry/$app:$image_tag"
  docker push "$registry/$app:$image_tag"
done

kubectl apply -f deploy/k8s/namespace.yaml
kubectl -n vidacruz create secret generic vidacruz-secrets \
  --from-env-file=.env --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f deploy/k8s/platform.yaml
kubectl apply -f deploy/k8s/apps.yaml

for app in triage assistant alert-receiver; do
  kubectl -n vidacruz set image "deployment/$app" "$app=$registry/$app:$image_tag"
done

for workload in statefulset/postgres statefulset/kafka statefulset/redis deployment/alert-receiver deployment/triage deployment/assistant; do
  kubectl -n vidacruz rollout status "$workload" --timeout=300s
done

kubectl -n vidacruz get pods,pvc,services
echo "Images deployed to AKS with tag: $image_tag"
echo 'Application Services remain ClusterIP-only. This script does not create a public app endpoint or TLS ingress.'

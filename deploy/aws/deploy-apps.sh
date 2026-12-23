#!/usr/bin/env bash
set -euo pipefail
umask 077

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
terraform_dir="$repo_root/deploy/aws/terraform"
cd "$repo_root"

for command_name in aws docker kubectl jq; do
  command -v "$command_name" >/dev/null || { echo "Missing required command: $command_name" >&2; exit 1; }
done
[[ -f .env ]] || { echo 'Create .env from .env.example and set deployment values.' >&2; exit 1; }

cluster_name=$(terraform -chdir="$terraform_dir" output -raw cluster_name)
region=$(terraform -chdir="$terraform_dir" output -raw aws_region)
repositories=$(terraform -chdir="$terraform_dir" output -json ecr_repository_urls)
image_tag=${IMAGE_TAG:-"build-$(git rev-parse --short HEAD 2>/dev/null || date -u +%Y%m%d%H%M%S)"}
account_id=$(aws sts get-caller-identity --query Account --output text)
expected_account=$(terraform -chdir="$terraform_dir" output -raw aws_account_id)
[[ "$account_id" == "$expected_account" ]] || { echo "Active AWS account $account_id does not match expected account $expected_account." >&2; exit 1; }
registry="${account_id}.dkr.ecr.${region}.amazonaws.com"

aws eks update-kubeconfig --region "$region" --name "$cluster_name" \
  --role-arn "$(terraform -chdir="$terraform_dir" output -raw cluster_admin_role_arn)"
aws ecr get-login-password --region "$region" | docker login --username AWS --password-stdin "$registry" >/dev/null
docker compose build triage assistant alert-receiver

for app in triage assistant alert-receiver; do
  repository=$(jq -r --arg app "$app" '.[$app]' <<<"$repositories")
  [[ "$repository" != null && -n "$repository" ]] || { echo "Missing ECR repository for $app" >&2; exit 1; }
  docker tag "ceiba2-${app}:latest" "${repository}:${image_tag}"
  docker push "${repository}:${image_tag}"
done

kubectl apply -f deploy/k8s/namespace.yaml
kubectl apply -f deploy/aws/k8s/storage-class.yaml
kubectl -n vidacruz create secret generic vidacruz-secrets \
  --from-env-file=.env --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f deploy/k8s/platform.yaml
kubectl apply -f deploy/k8s/apps.yaml

for app in triage assistant alert-receiver; do
  repository=$(jq -r --arg app "$app" '.[$app]' <<<"$repositories")
  kubectl -n vidacruz set image "deployment/${app}" "${app}=${repository}:${image_tag}"
done

for workload in statefulset/postgres statefulset/kafka deployment/redis deployment/alert-receiver deployment/triage deployment/assistant; do
  kubectl -n vidacruz rollout status "$workload" --timeout=300s
done

kubectl -n vidacruz get pods,pvc,services
echo "Images deployed with immutable tag: ${image_tag}"
echo 'Business APIs remain ClusterIP-only. Use kubectl port-forward for a private smoke check; add a reviewed TLS ingress before publishing an AWS endpoint.'

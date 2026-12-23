#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
terraform_dir="$repo_root/deploy/aws/terraform"

for command_name in aws kubectl terraform jq; do
  command -v "$command_name" >/dev/null || { echo "Missing required command: $command_name" >&2; exit 1; }
done

echo 'WARNING: this removes the EKS environment, ECR images, and Kubernetes PVC data (PostgreSQL, Kafka, Redis).' >&2
echo 'Back up any data you need before continuing. Use synthetic challenge data only.' >&2
expected_account=$(terraform -chdir="$terraform_dir" output -raw aws_account_id)
region=$(terraform -chdir="$terraform_dir" output -raw aws_region)
cluster_name=$(terraform -chdir="$terraform_dir" output -raw cluster_name)
current_account=$(aws sts get-caller-identity --query Account --output text)
[[ "$current_account" == "$expected_account" ]] || { echo "Active AWS account $current_account does not match expected account $expected_account." >&2; exit 1; }
echo "Target AWS account: $current_account"
aws eks update-kubeconfig --region "$region" --name "$cluster_name" \
  --role-arn "$(terraform -chdir="$terraform_dir" output -raw cluster_admin_role_arn)" >/dev/null
read -r -p 'Type DELETE-VIDACRUZ-DATA to continue: ' confirmation
[[ "$confirmation" == 'DELETE-VIDACRUZ-DATA' ]] || { echo 'Cancelled; resources were not changed.'; exit 1; }

if kubectl get namespace vidacruz >/dev/null 2>&1; then
  kubectl -n vidacruz get pvc
  read -r -p 'Type REMOVE-PERSISTENT-DATA to delete the namespace and its PVCs: ' pvc_confirmation
  [[ "$pvc_confirmation" == 'REMOVE-PERSISTENT-DATA' ]] || { echo 'Cancelled before deleting Kubernetes data.'; exit 1; }
  kubectl delete namespace vidacruz --wait=true --timeout=10m
  for attempt in $(seq 1 60); do
    remaining_pvs=$(kubectl get pv -o name)
    [[ -z "$remaining_pvs" ]] && break
    sleep 10
  done
  [[ -z "$(kubectl get pv -o name)" ]] || {
    echo 'PersistentVolumes remain. Stopping before cluster deletion so the CSI driver can finish cleanup.' >&2
    exit 1
  }
fi

repositories=$(terraform -chdir="$terraform_dir" output -json ecr_repository_urls)
for app in triage assistant alert-receiver; do
  repository=$(jq -r --arg app "$app" '.[$app]' <<<"$repositories")
  aws ecr delete-repository --repository-name "vidacruz/$app" --force --region "$region" >/dev/null
  echo "Deleted ECR repository for $app (${repository##*/})."
done

terraform -chdir="$terraform_dir" destroy

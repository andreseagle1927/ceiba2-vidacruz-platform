#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
terraform_dir="$repo_root/deploy/aws/terraform"
plan_file="$terraform_dir/.aws.tfplan"

[[ -f "$plan_file" ]] || {
  echo 'No saved plan found. Run deploy/aws/plan.sh and review its output first.' >&2
  exit 1
}

echo 'This creates billable AWS resources and IAM roles. AWS Free Plan credits will be consumed while the cluster runs.' >&2
expected_account=$(awk -F '"' '/^[[:space:]]*aws_account_id[[:space:]]*=/ { print $2; exit }' "$terraform_dir/terraform.tfvars")
[[ "$expected_account" =~ ^[0-9]{12}$ ]] || { echo 'Could not read the expected 12-digit account ID from terraform.tfvars.' >&2; exit 1; }
current_account=$(aws sts get-caller-identity --query Account --output text)
[[ "$current_account" == "$expected_account" ]] || {
  echo "Active AWS account $current_account does not match expected account $expected_account." >&2
  exit 1
}
echo "Target AWS account: $current_account"
read -r -p 'Type CREATE-VIDACRUZ-EKS to apply the reviewed plan: ' confirmation
[[ "$confirmation" == 'CREATE-VIDACRUZ-EKS' ]] || { echo 'Cancelled; no AWS resources were created.'; exit 1; }

terraform -chdir="$terraform_dir" apply "$plan_file"
aws eks update-kubeconfig \
  --region "$(terraform -chdir="$terraform_dir" output -raw aws_region)" \
  --name "$(terraform -chdir="$terraform_dir" output -raw cluster_name)" \
  --role-arn "$(terraform -chdir="$terraform_dir" output -raw cluster_admin_role_arn)"

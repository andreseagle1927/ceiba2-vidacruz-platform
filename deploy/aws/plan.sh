#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
terraform_dir="$repo_root/deploy/aws/terraform"

command -v terraform >/dev/null || { echo 'Install Terraform >= 1.17.3 first.' >&2; exit 1; }
command -v aws >/dev/null || { echo 'AWS CLI is required; run this from authenticated AWS CloudShell.' >&2; exit 1; }
[[ -f "$terraform_dir/terraform.tfvars" ]] || {
  echo 'Create deploy/aws/terraform/terraform.tfvars from terraform.tfvars.example and set admin_cidr to a real restricted /32.' >&2
  exit 1
}
expected_account=$(awk -F '"' '/^[[:space:]]*aws_account_id[[:space:]]*=/ { print $2; exit }' "$terraform_dir/terraform.tfvars")
admin_cidr=$(awk -F '"' '/^[[:space:]]*admin_cidr[[:space:]]*=/ { print $2; exit }' "$terraform_dir/terraform.tfvars")
[[ "$admin_cidr" != "203.0.113.10/32" ]] || {
  echo 'Replace the documentation-only admin_cidr with the current CloudShell egress IP plus /32.' >&2
  exit 1
}
current_account=$(aws sts get-caller-identity --query Account --output text)
[[ "$current_account" == "$expected_account" ]] || {
  echo "Active AWS account $current_account does not match expected account $expected_account." >&2
  exit 1
}
echo "Planning against AWS account $current_account; this command does not create resources."

terraform -chdir="$terraform_dir" init
terraform -chdir="$terraform_dir" plan -out="$terraform_dir/.aws.tfplan"
echo 'Plan only: no AWS resources were created. Review the plan before running apply.sh.'

#!/usr/bin/env bash
set -euo pipefail

port=${AWS_EMULATOR_PORT:-9297}
emulator_dir="$HOME/.aws/emulator/$port"
aws_cli=${AWS_CLI:-aws}

for command_name in "$aws_cli" curl; do
  command -v "$command_name" >/dev/null || { echo "Missing command: $command_name" >&2; exit 1; }
done

for variable_name in $(compgen -v AWS_); do
  [[ "$variable_name" == AWS_CLI ]] || unset "$variable_name"
done
for file_name in config emulator_credentials ca.pem; do
  [[ -r "$emulator_dir/$file_name" ]] || {
    echo "Missing $emulator_dir/$file_name; start the emulator first." >&2
    exit 1
  }
done

export AWS_CONFIG_FILE="$emulator_dir/config"
export AWS_SHARED_CREDENTIALS_FILE="$emulator_dir/emulator_credentials"
export AWS_CA_BUNDLE="$emulator_dir/ca.pem"
export AWS_ENDPOINT_URL="https://127.0.0.1:$port"
export AWS_EC2_METADATA_DISABLED=true
export AWS_DISABLE_HOST_PREFIX_INJECTION=true
export AWS_REGION=us-east-1
export AWS_DEFAULT_REGION=us-east-1

curl --fail --silent --show-error --cacert "$AWS_CA_BUNDLE" \
  "$AWS_ENDPOINT_URL/__admin/health" >/dev/null
echo 'Health check passed.'

cluster_list=$("$aws_cli" eks list-clusters --output json)
echo "EKS list-clusters passed: $cluster_list"

repository_name=vidacruz-emulator-smoke
"$aws_cli" ecr create-repository --repository-name "$repository_name" >/dev/null
"$aws_cli" ecr describe-repositories --repository-names "$repository_name" >/dev/null
"$aws_cli" ecr delete-repository --repository-name "$repository_name" >/dev/null
echo 'ECR create, describe, and delete passed.'
echo 'All requests used the local HTTPS emulator endpoint; no AWS account credentials were loaded.'

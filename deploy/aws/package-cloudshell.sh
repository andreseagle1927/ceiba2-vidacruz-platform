#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
archive="$repo_root/vidacruz-aws-source.tar.gz"

tar -czf "$archive" -C "$repo_root" \
  --exclude='**/target' \
  --exclude='**/node_modules' \
  --exclude='**/.env' \
  --exclude='.git' \
  pom.xml mvnw .mvn triage-service assistant-service alert-receiver \
  docker-compose.yml deploy/k8s deploy/aws

chmod 600 "$archive"
echo "Created source archive without .env: $archive"
echo 'Upload this archive to AWS CloudShell. Transfer .env separately only after CloudShell is ready, and set mode 600 there.'

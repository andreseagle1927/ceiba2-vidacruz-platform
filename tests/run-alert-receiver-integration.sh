#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$repo_root"
project=${CEIBA_ALERT_TEST_PROJECT:-ceiba2-alert-integration}
compose=(docker compose -p "$project" -f tests/alert-receiver-integration.yml)
cleanup() { "${compose[@]}" down -v >/dev/null; }
trap cleanup EXIT

"${compose[@]}" up -d --build
node tests/alert-receiver-live-integration.mjs

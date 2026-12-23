#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$repo_root"
project=${CEIBA_E2E_PROJECT:-ceiba2-e2e-transaction}
compose=(docker compose -p "$project" -f tests/e2e-transaction.compose.yml)
cleanup() { "${compose[@]}" down -v >/dev/null; }
trap cleanup EXIT

"${compose[@]}" up -d --build
CEIBA_E2E_PROJECT="$project" node tests/e2e-transaction.mjs

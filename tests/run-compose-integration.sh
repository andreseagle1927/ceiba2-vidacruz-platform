#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$repo_root"
project=${CEIBA_TEST_PROJECT:-ceiba2-integration}
compose=(docker compose -p "$project" -f tests/compose.integration.yml)

cleanup() {
  "${compose[@]}" down -v >/dev/null
}
trap cleanup EXIT

"${compose[@]}" up -d postgres kafka redis

ready=false
for _ in $(seq 1 60); do
  if "${compose[@]}" exec -T postgres pg_isready -U triage >/dev/null 2>&1 \
      && "${compose[@]}" exec -T redis redis-cli ping 2>/dev/null | grep -qx 'PONG' \
      && "${compose[@]}" exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 1
done
if [[ "$ready" != true ]]; then
  echo 'Integration dependencies did not become ready.' >&2
  exit 1
fi

DB_PASSWORD=$("${compose[@]}" config --format json | python3 -c 'import json,sys; print(json.load(sys.stdin)["services"]["postgres"]["environment"]["POSTGRES_PASSWORD"])')
export DB_PASSWORD
export CEIBA_COMPOSE_INTEGRATION=true
export CEIBA_TEST_POSTGRES=localhost:25432
export CEIBA_TEST_KAFKA=localhost:29094
export CEIBA_TEST_REDIS_HOST=localhost
export CEIBA_TEST_REDIS_PORT=26379

maven_args=()
if [[ -n "${CEIBA_TEST_MODULE:-}" ]]; then
  maven_args+=(-pl "$CEIBA_TEST_MODULE")
fi
./mvnw "${maven_args[@]}" test

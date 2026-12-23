#!/usr/bin/env bash
set -euo pipefail

emulator_bin=${AWS_EMULATOR_BIN:-$HOME/.local/bin/aws-emulator}
port=${AWS_EMULATOR_PORT:-9297}
data_dir="$HOME/.aws/emulator"
unit_name="ceiba-aws-emulator-$port"

command -v systemd-run >/dev/null && command -v systemctl >/dev/null || {
  echo 'A systemd user session is required by this launcher.' >&2
  exit 1
}
[[ -x "$emulator_bin" ]] || {
  echo "AWS Emulator binary not found: $emulator_bin" >&2
  exit 1
}

mkdir -p "$data_dir"
if curl --fail --silent --max-time 2 --cacert "$data_dir/$port/ca.pem" \
  "https://127.0.0.1:$port/__admin/health" >/dev/null 2>&1; then
  echo "AWS Emulator is already healthy at https://127.0.0.1:$port."
  exit 0
fi

systemd-run --user --unit="$unit_name" --collect \
  --property=Restart=on-failure --property=RestartSec=2s \
  --setenv=EMULATOR_TELEMETRY=off \
  "$emulator_bin" -p "$port"

for attempt in $(seq 1 30); do
  if [[ -r "$data_dir/$port/ca.pem" ]] && curl --fail --silent --max-time 2 \
    --cacert "$data_dir/$port/ca.pem" "https://127.0.0.1:$port/__admin/health" >/dev/null; then
    echo "AWS Emulator is healthy at https://127.0.0.1:$port; local emulator only."
    exit 0
  fi
  sleep 1
done

echo "AWS Emulator did not become healthy; inspect: journalctl --user -u $unit_name.service" >&2
exit 1

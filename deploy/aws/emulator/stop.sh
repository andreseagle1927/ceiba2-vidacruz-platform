#!/usr/bin/env bash
set -euo pipefail

port=${AWS_EMULATOR_PORT:-9297}
unit_name="ceiba-aws-emulator-$port.service"

if systemctl --user is-active --quiet "$unit_name"; then
  systemctl --user stop "$unit_name"
  echo 'AWS Emulator stopped. Emulated resources are ephemeral and have been cleared.'
else
  echo "AWS Emulator service $unit_name is not active."
fi

#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
version=$(cat "$script_dir/.terraform-version")
architecture=$(uname -m)
case "$architecture" in
  x86_64) terraform_arch=amd64 ;;
  aarch64|arm64) terraform_arch=arm64 ;;
  *) echo "Unsupported CloudShell architecture: $architecture" >&2; exit 1 ;;
esac

work_dir=$(mktemp -d)
trap 'rm -rf "$work_dir"' EXIT
archive="terraform_${version}_linux_${terraform_arch}.zip"
base_url="https://releases.hashicorp.com/terraform/${version}"
curl -fsSLo "$work_dir/$archive" "$base_url/$archive"
curl -fsSLo "$work_dir/SHA256SUMS" "$base_url/terraform_${version}_SHA256SUMS"
(cd "$work_dir" && grep " $archive$" SHA256SUMS | sha256sum --check --status)
unzip -q "$work_dir/$archive" -d "$work_dir/bin"
install -D -m 0755 "$work_dir/bin/terraform" "$HOME/.local/bin/terraform"
echo 'Terraform installed in ~/.local/bin/terraform:'
"$HOME/.local/bin/terraform" -version

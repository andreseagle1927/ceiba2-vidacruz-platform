#!/usr/bin/env bash
set -euo pipefail
remote=${1:-hetzner-nl}
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
recovery_dir=${XDG_DATA_HOME:-$HOME/.local/share}/vidacruz-vault/recovery
age_bin=${VIDACRUZ_AGE_BIN:-$HOME/.local/bin/age}
ssh_public_key=${VIDACRUZ_RECOVERY_SSH_PUBKEY:-$HOME/.ssh/id_ed25519.pub}
ssh_private_key=${VIDACRUZ_RECOVERY_SSH_KEY:-$HOME/.ssh/id_ed25519}
[[ -x "$age_bin" && -r "$ssh_public_key" && -r "$ssh_private_key" ]] || { echo 'age and the passphrase-protected SSH identity are required for recovery-share encryption.' >&2; exit 1; }
umask 077
mkdir -p "$recovery_dir"
chmod 700 "$(dirname "$recovery_dir")" "$recovery_dir"
root_file="$recovery_dir/bootstrap-root.json"
if [[ -e "$root_file" ]]; then
  echo 'A bootstrap token file already exists; resolve or revoke it before initializing again.' >&2
  exit 1
fi
init_json=$(mktemp "$recovery_dir/.bootstrap.XXXXXX")
trap 'shred -u -- "$init_json"' EXIT

if ! ssh -o BatchMode=yes "$remote" 'sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf get namespace vault >/dev/null 2>&1'; then
  ssh -o BatchMode=yes "$remote" 'cd /home/andres/CEIBA2 && sudo -n ./deploy/vault/install-hetzner.sh'
fi
"$repo_root/deploy/vault/prepare-client-trust.sh" "$remote"
ssh -o BatchMode=yes "$remote" 'sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf -n vault exec vault-0 -- env VAULT_ADDR=https://127.0.0.1:8200 VAULT_CACERT=/vault/userconfig/vault-server-tls/tls.crt vault operator init -key-shares=3 -key-threshold=2 -format=json' > "$init_json"
chmod 600 "$init_json"
python3 - "$init_json" "$recovery_dir" "$root_file" <<'PY'
import json, os, pathlib, sys
payload = json.loads(pathlib.Path(sys.argv[1]).read_text())
folder = pathlib.Path(sys.argv[2])
for index, value in enumerate(payload["unseal_keys_b64"], 1):
    path = folder / f"share-{index}.plain"
    path.write_text(value + "\n")
    os.chmod(path, 0o600)
root = pathlib.Path(sys.argv[3])
root.write_text(json.dumps({"root_token": payload["root_token"]}) + "\n")
os.chmod(root, 0o600)
print("Captured the three recovery shares and temporary bootstrap token without printing values.")
PY
for index in 1 2 3; do
  "$age_bin" -R "$ssh_public_key" -o "$recovery_dir/share-$index.age" "$recovery_dir/share-$index.plain"
  chmod 600 "$recovery_dir/share-$index.age"
  shred -u -- "$recovery_dir/share-$index.plain"
done
for index in 1 2; do
  "$age_bin" -d -i "$ssh_private_key" "$recovery_dir/share-$index.age" | \
    ssh -o BatchMode=yes "$remote" 'cd /home/andres/CEIBA2 && sudo -n ./deploy/vault/unseal-on-hetzner.sh'
done
ssh -o BatchMode=yes "$remote" 'cd /home/andres/CEIBA2 && sudo -n ./deploy/vault/configure-on-hetzner.sh' < "$root_file"
printf 'Vault bootstrap configuration is complete. The temporary root token remains in %s until app cutover and revocation.\n' "$root_file"

#!/usr/bin/env bash
set -euo pipefail
remote=${1:-hetzner-nl}
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
tmpdir=$(mktemp -d)
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1], ignore_errors=True)" "$tmpdir"' EXIT

ssh -o BatchMode=yes "$remote" 'sudo -n cat /etc/vidacruz-vault/vault.crt' > "$tmpdir/vault.crt"
keytool -importcert -noprompt -alias vidacruz-vault \
  -file "$tmpdir/vault.crt" -keystore "$tmpdir/truststore.p12" \
  -storetype PKCS12 -storepass vidacruz-public-ca-2026 >/dev/null 2>&1
scp -q "$tmpdir/truststore.p12" "$remote:/tmp/vidacruz-vault-truststore.p12"
ssh -o BatchMode=yes "$remote" 'sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf -n vidacruz create secret generic vault-client-trust --from-file=truststore.p12=/tmp/vidacruz-vault-truststore.p12 --from-file=vault.crt=/etc/vidacruz-vault/vault.crt --dry-run=client -o yaml | sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf apply -f - >/dev/null && sudo -n python3 -c "from pathlib import Path; Path(\"/tmp/vidacruz-vault-truststore.p12\").unlink(missing_ok=True)"'
printf 'Vault client trust is installed in namespace vidacruz.\n'

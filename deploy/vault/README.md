# Vault operations for VidaCruz

This runbook describes the Vault instance currently serving VidaCruz on the Hetzner Kubernetes cluster.

## Live configuration

- HashiCorp Helm chart `0.34.1`; Vault image `2.2.3`.
- Dedicated `vault` namespace, internal ClusterIP service at `https://vault.vault.svc:8200`, TLS verification enabled.
- Integrated Storage Raft with one replica, a 10 GiB data PVC and a 5 GiB audit PVC using `csi-rawfile-default`.
- KV v2 mount `secret`, Kubernetes auth, file audit device, and separate least-privilege policies for the four service accounts.
- No public Vault ingress. The public app remains at `https://vidacruz.adrenocromo.com`.

The cluster has one Hetzner node. Raft and PVC persistence protect against a Vault pod restart; they do not provide host-level availability or host-loss recovery. There is no automated off-host Vault snapshot/restore configured yet. Treat this as a live development deployment, not a highly available production secret service.

## Service access

| Consumer | Kubernetes role / service account | KV v2 record | Permission |
| --- | --- | --- | --- |
| Triage | `vidacruz-triage` | `secret/triage-service` | Read this record and Spring's empty application context paths |
| Assistant | `vidacruz-assistant` | `secret/assistant-service` | Read this record and Spring's empty application context paths |
| Alert receiver | `vidacruz-alert-receiver` | `secret/alert-receiver` | Read this record only |
| PostgreSQL initializer | `vidacruz-postgres` | `secret/triage-service` | Read this record to initialize the database container |

The Vault server service account alone can create Kubernetes TokenReviews. App service accounts do not receive cluster-wide TokenReview privileges. Policies are in the adjacent `*-read.hcl` files.

Triage and Assistant use Spring Cloud Vault with the `vault` profile. The alert receiver logs in at startup and reads its API key. PostgreSQL's init container fetches `DB_PASSWORD` into an in-memory `emptyDir`; the value is not in its Pod environment specification or a Kubernetes Secret. Restarting PostgreSQL requires Vault to be reachable and unsealed.

## Bootstrap and unseal

The live install was initialized using `deploy/vault/bootstrap-hetzner.sh hetzner-nl`. The script encrypts all three Shamir shares to the existing passphrase-protected `~/.ssh/id_ed25519` identity using age. The encrypted files are:

```text
~/.local/share/vidacruz-vault/recovery/share-1.age
~/.local/share/vidacruz-vault/recovery/share-2.age
~/.local/share/vidacruz-vault/recovery/share-3.age
```

Files are mode `0600` in a mode `0700` directory. The laptop disk itself is not encrypted, but current share files are age ciphertext and the matching SSH private identity is passphrase-protected. All shares are still on one device and encrypted to the same key, so they are not held by separate custodians and this is not an off-host backup. Move threshold shares to separate offline encrypted storage. Do not copy shares into this repository, a project `.env`, shell history, or chat.

Vault uses Shamir threshold 2 of 3. After a host restart or Vault seal event, decrypt any two shares and stream them individually to SSH stdin. Age will prompt for the SSH key passphrase:

```sh
~/.local/bin/age -d -i ~/.ssh/id_ed25519 ~/.local/share/vidacruz-vault/recovery/share-1.age | ssh hetzner-nl 'cd /home/andres/CEIBA2 && sudo -n ./deploy/vault/unseal-on-hetzner.sh'
~/.local/bin/age -d -i ~/.ssh/id_ed25519 ~/.local/share/vidacruz-vault/recovery/share-2.age | ssh hetzner-nl 'cd /home/andres/CEIBA2 && sudo -n ./deploy/vault/unseal-on-hetzner.sh'
```

The bootstrap root token was revoked after migration and its temporary local file was deleted. Applications authenticate with short-lived Kubernetes roles; they do not use the root token. Do not create a replacement root token for routine operations.

## Secret migration and verification

The source Kubernetes Secret was read in memory and migrated into the three KV records. The migration script compared each stored record with the source without printing values. All four consumers restarted and became Ready while the Kubernetes source Secret was absent, which verifies the active dependency path through Vault. The remote project `.env` files were removed; the local workspace `.env` now contains development-only values and is ignored by Git.

To verify service state without exposing credentials:

```sh
ssh hetzner-nl 'sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf -n vault get pods,pvc,svc'
ssh hetzner-nl 'sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf -n vidacruz get pods'
```

Do not use `kubectl get secret -o yaml`, `env`, `describe`, or Vault CLI output in shared logs. A secret deletion from Kubernetes does not erase historic etcd snapshots or backups; rotate credentials if those historical copies are in an untrusted boundary.

## Recovery and operating limits

- Vault is one node; a node or disk loss can lose the Vault data and audit PVCs.
- No recurring off-host Vault snapshot is configured. Before production use, add encrypted snapshots to a separate failure domain and rehearse a restore.
- The current local share files are age-encrypted to a passphrase-protected SSH key, but they are co-located on one unencrypted laptop. Store threshold shares offline with separate trusted custodians before relying on Vault.
- The self-signed TLS certificate is stored in Kubernetes and its public certificate is installed under `/etc/vidacruz-vault/vault.crt` on Hetzner. Plan certificate renewal before expiry.
- Update `APP_API_KEY` in all three application records together, then restart Triage, Assistant and alert receiver. For an LLM key update, change Assistant's record and restart Assistant. Rotate the PostgreSQL role password with a coordinated SQL `ALTER ROLE` plus Vault update; changing only the Vault value does not change an existing database role.
- Review Vault audit logs and PVC capacity. Do not place patient records or other application data in Vault.

## Files

- `values-hetzner.yaml`: pinned chart values, TLS, Raft PVCs and resource limits.
- `install-hetzner.sh`: creates the Vault namespace, TLS secret, TokenReview RBAC and Helm release.
- `bootstrap-hetzner.sh`: initializes Vault, captures recovery shares locally, unseals, configures policies and migrates the current Kubernetes secret.
- `configure-vault.py`: configures KV v2, Kubernetes auth, roles, policies and audit logging; never prints values.
- `unseal-on-hetzner.sh`: reads one unseal share from stdin.

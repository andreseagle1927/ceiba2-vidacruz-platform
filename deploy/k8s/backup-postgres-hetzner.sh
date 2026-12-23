#!/usr/bin/env bash
set -euo pipefail

namespace=${VIDACRUZ_NAMESPACE:-vidacruz}
backup_dir=${VIDACRUZ_BACKUP_DIR:-/home/andres/backups/vidacruz/postgres}
kubectl=(sudo -n /snap/k8s/current/bin/kubectl --kubeconfig=/etc/kubernetes/admin.conf)
timestamp=$(date -u +%Y%m%dT%H%M%SZ)
archive="$backup_dir/vidacruz-postgres-$timestamp.dump"
partial="$archive.partial"
pod_archive="/tmp/vidacruz-postgres-validation-$timestamp.dump"

umask 077
install -d -m 700 "$backup_dir"
cleanup() {
  rm -f "$partial"
  "${kubectl[@]}" -n "$namespace" exec postgres-0 -- rm -f "$pod_archive" >/dev/null 2>&1 || true
}
trap cleanup EXIT

"${kubectl[@]}" -n "$namespace" exec postgres-0 -- sh -c \
  'PGPASSWORD="$POSTGRES_PASSWORD" exec pg_dump --format=custom --no-owner --username="$POSTGRES_USER" "$POSTGRES_DB"' \
  >"$partial"

test -s "$partial"
"${kubectl[@]}" -n "$namespace" cp "$partial" "postgres-0:$pod_archive"
"${kubectl[@]}" -n "$namespace" exec postgres-0 -- pg_restore --list "$pod_archive" >/dev/null
"${kubectl[@]}" -n "$namespace" exec postgres-0 -- rm -f "$pod_archive"
mv "$partial" "$archive"
chmod 600 "$archive"
find "$backup_dir" -maxdepth 1 -type f -name 'vidacruz-postgres-*.dump' -mtime +14 -delete
printf 'Created and verified %s\n' "$archive"

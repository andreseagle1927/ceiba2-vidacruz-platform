#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
host_config=/etc/nginx/sites-available/vidacruz.conf
enabled_config=/etc/nginx/sites-enabled/vidacruz.conf
challenge_dir=/var/www/letsencrypt/.well-known/acme-challenge
certificate=/etc/letsencrypt/live/vidacruz.adrenocromo.com/fullchain.pem

sudo -n install -d -m 755 "$challenge_dir" /etc/nginx/sites-available /etc/nginx/sites-enabled

if [[ ! -s "$certificate" ]]; then
  bootstrap=$(mktemp)
  trap 'rm -f "$bootstrap"' EXIT
  cat >"$bootstrap" <<'NGINX'
server {
    listen 80;
    listen [::]:80;
    server_name vidacruz.adrenocromo.com;
    location ^~ /.well-known/acme-challenge/ { root /var/www/letsencrypt; }
    location / { return 404; }
}
NGINX
  sudo -n install -m 644 "$bootstrap" "$host_config"
  sudo -n ln -sfn "$host_config" "$enabled_config"
  sudo -n nginx -t
  sudo -n systemctl reload nginx
  sudo -n certbot certonly --webroot -w /var/www/letsencrypt \
    -d vidacruz.adrenocromo.com --non-interactive --agree-tos \
    --register-unsafely-without-email
fi

sudo -n install -m 644 "$repo_root/deploy/nginx/vidacruz.conf" "$host_config"
sudo -n ln -sfn "$host_config" "$enabled_config"
sudo -n nginx -t
sudo -n systemctl reload nginx

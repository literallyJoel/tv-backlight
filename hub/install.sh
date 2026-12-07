#!/usr/bin/env bash
# Installs or updates the hub on this machine: its npm dependencies, the systemd service and the DNS-SD
# record the TV finds it by. Run it as the user the service should run as (not with sudo), from the
# directory holding the hub, with hub.env beside it (see hub.env.example). It asks for sudo itself.
set -euo pipefail
cd "$(dirname "$0")"
DIR=$PWD

fail() { echo "install: $*" >&2; exit 1; }
[[ $EUID -ne 0 ]] || fail "run as the service's user, not root"
[[ -f hub.env ]] || fail "copy hub.env.example to $DIR/hub.env and set GOVEE_IP"
set -a
# shellcheck source=/dev/null # created on the hub
source ./hub.env
set +a
[[ -n "${GOVEE_IP:-}" ]] || fail "set GOVEE_IP in $DIR/hub.env"
NODE=${NODE:-$(command -v node || true)}
[[ -x "$NODE" ]] || fail "node not found: set NODE in $DIR/hub.env"
PATH="$(dirname "$NODE"):$PATH" # npm runs with this node

# Reinstalling is slow on a small Pi, so only when the lockfile has changed.
if ! cmp -s package-lock.json node_modules/.installed-lock; then
    npm ci --omit=dev
    cp package-lock.json node_modules/.installed-lock
fi

sed -e "s|@USER@|$(id -un)|" -e "s|@DIR@|$DIR|g" -e "s|@NODE@|$NODE|" govee-matter.service \
    | sudo tee /etc/systemd/system/govee-matter.service >/dev/null
sed "s|@PORT@|${HUB_PORT:-8738}|" tv-backlight-hub.service | sudo tee /etc/avahi/services/tv-backlight-hub.service >/dev/null
sudo systemctl daemon-reload
sudo systemctl enable govee-matter
sudo systemctl restart govee-matter
sleep 5
systemctl is-active govee-matter

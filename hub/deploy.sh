#!/usr/bin/env bash
# Copies the hub to another machine over SSH and runs install.sh there. Asks for its sudo password.
#   [HUB=<ssh host>] [HUB_DIR=<directory under its home>] hub/deploy.sh     # or set them in .env
# The first time, create hub.env in that directory on the hub (see hub.env.example).
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=/dev/null # gitignored, so not there to check
[[ -f .env ]] && { set -a; source .env; set +a; } # local settings, see .env.example
HUB=${HUB:-zigpi}
DIR=${HUB_DIR:-govee-matter}
cd hub
for f in *.js; do node --check "$f"; done
ssh "$HUB" mkdir -p "$DIR"
scp -q ./*.js package.json package-lock.json install.sh hub.env.example govee-matter.service tv-backlight-hub.service "$HUB:$DIR/"
ssh -t "$HUB" "bash $DIR/install.sh"

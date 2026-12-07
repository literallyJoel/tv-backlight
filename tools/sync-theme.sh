#!/usr/bin/env bash
# Copies the generated Bandstand theme into the app. The copied files are generated: never edit them,
# change the Bandstand project and run this again.
#   tools/sync-theme.sh                      # from ../bandstand/dist/android (run `npm run build` there first)
#   tools/sync-theme.sh bandstand-android-<version>.zip   # from a release asset
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/app/src/main"
if [[ $# -gt 0 ]]; then
  TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
  unzip -q "$1" -d "$TMP"
  SRC=$(dirname "$(find "$TMP" -path '*/java/bandstand/Bandstand.kt' | head -1)")/../..
else
  SRC="${BANDSTAND_DIST:-$ROOT/../bandstand/dist/android}"
fi
[[ -f "$SRC/java/bandstand/Bandstand.kt" ]] || { echo "No Bandstand android output at $SRC" >&2; exit 1; }
cp -R "$SRC/." "$DEST/"
echo "Bandstand theme synced from $SRC"

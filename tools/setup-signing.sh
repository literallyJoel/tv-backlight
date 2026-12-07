#!/usr/bin/env bash
# One-time setup for release builds. Copies your debug keystore to a stable place and writes the
# gitignored keystore.properties that points at it. Release APKs then carry the same signing key as the
# debug build already on the TV, so each release installs over the app without an uninstall.
#
#   tools/setup-signing.sh
#
# Keep ~/.config/tv-backlight/signing.jks safe (back it up). If it is lost, the next update cannot
# install over the app: the TV has to uninstall first, which deletes its settings.
set -euo pipefail

cd "$(dirname "$0")/.."
# shellcheck source=/dev/null # gitignored, so not there to check
[[ -f .env ]] && { set -a; source .env; set +a; } # local settings, see .env.example

SOURCE=${DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}
KEY_DIR=$HOME/.config/tv-backlight
KEYSTORE=$KEY_DIR/signing.jks
PROPS=keystore.properties
ALIAS=androiddebugkey
PASSWORD=android

fail() { echo "setup-signing: $*" >&2; exit 1; }

[[ -f "$SOURCE" ]] || fail "no debug keystore at $SOURCE (set DEBUG_KEYSTORE to the keystore the TV app was installed with)"
[[ -e "$KEYSTORE" ]] && fail "refusing to overwrite $KEYSTORE. Delete it yourself if you really mean to replace it"
[[ -e "$PROPS" ]] && fail "refusing to overwrite $PROPS. Delete it yourself to start again"

KEYTOOL=${JAVA_HOME:+$JAVA_HOME/bin/keytool}
[[ -x "$KEYTOOL" ]] || KEYTOOL=$(command -v keytool || true)
[[ -n "$KEYTOOL" ]] || fail "keytool not found (set JAVA_HOME to a JDK 17 install)"

mkdir -p "$KEY_DIR"
chmod 700 "$KEY_DIR"
install -m 600 "$SOURCE" "$KEYSTORE"

# Check the copy opens with the expected alias and password, and record its certificate fingerprint.
# release.sh refuses any APK signed with a different certificate.
fingerprint=$("$KEYTOOL" -list -v -keystore "$KEYSTORE" -storepass "$PASSWORD" -alias "$ALIAS" 2>/dev/null \
    | sed -n 's/^[[:space:]]*SHA256: //p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f' || true)
if [[ ! "$fingerprint" =~ ^[0-9a-f]{64}$ ]]; then
    rm -f "$KEYSTORE"
    fail "the copied keystore doesn't open with alias $ALIAS and password $PASSWORD"
fi

umask 077
cat > "$PROPS" <<EOF
# Release signing for tools/release.sh and assembleRelease. Gitignored: never commit this file.
# Same key as the debug build on the TV, so releases install over it.
storeFile=$KEYSTORE
storePassword=$PASSWORD
keyAlias=$ALIAS
keyPassword=$PASSWORD
# SHA-256 of the signing certificate. release.sh refuses an APK signed with any other key.
certSha256=$fingerprint
EOF
chmod 600 "$PROPS"

echo "Signing key copied to $KEYSTORE (mode 600)."
echo "Wrote $PROPS (mode 600). Certificate SHA-256: $fingerprint"
echo "Back up $KEYSTORE. Losing it means the next update needs an uninstall first."

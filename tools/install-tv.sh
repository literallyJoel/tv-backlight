#!/usr/bin/env bash
# Build the app, install it on the TV over adb, and enable its accessibility service
# (Android TV hides the toggle for sideloaded services, so adb is the way in). The app finds the hub by
# itself; to point it at a fixed address on a debug build:
#   adb shell am broadcast -a io.github.literallyjoel.tvbacklight.ACTION --es hub_address 192.168.1.20:8738
#
#   TV=<tv-ip>:5555 tools/install-tv.sh     # or set TV in .env
#
# Firmware-specific steps live in tools/platforms/<manufacturer>.sh, where <manufacturer> is
# ro.product.manufacturer lower-cased. If that file exists it is sourced and its platform_setup runs.
set -euo pipefail

cd "$(dirname "$0")/.."
# shellcheck source=/dev/null # gitignored, so not there to check
[[ -f .env ]] && { set -a; source .env; set +a; } # local settings, see .env.example
: "${TV:?set TV to the adb address of the TV, e.g. 192.168.1.50:5555 (in .env or the environment)}"
ADB=${ADB:-$(command -v adb || echo "${ANDROID_HOME:-}/platform-tools/adb")}
PKG=io.github.literallyjoel.tvbacklight
SVC=$PKG/$PKG.BacklightService

./gradlew -q assembleDebug

echo "Installing to $TV"
"$ADB" connect "$TV" >/dev/null
a() { "$ADB" -s "$TV" "$@"; }
a install -r app/build/outputs/apk/debug/app-debug.apk

# Firmware-specific setup, chosen by the TV's manufacturer (generic TVs have no file).
MFR=$(a shell getprop ro.product.manufacturer 2>/dev/null | tr -d '\r' | tr '[:upper:]' '[:lower:]' || true)
if [[ "$MFR" =~ ^[a-z0-9_-]+$ && -f "tools/platforms/$MFR.sh" ]]; then
  echo "Firmware: $MFR"
  # shellcheck source=/dev/null # chosen at run time
  source "tools/platforms/$MFR.sh"
  platform_setup
fi

# In-app updates hand the APK to PackageInstaller; without this app-op the TV refuses to start an install.
a shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow 2>/dev/null || echo "note: REQUEST_INSTALL_PACKAGES app-op not present"

# Android rewrites the enabled-services list and restarts the process while it finishes the package
# update, so (re)enable our entry and give the bind time; never leave it removed.
current_services() {
  local v
  v=$(a shell settings get secure enabled_accessibility_services | tr -d '\r')
  [[ "$v" == "null" ]] && v=""
  printf '%s' "$v"
}

enable_service() {
  local current new
  current=$(current_services)
  if [[ "$current" != *"$SVC"* ]]; then
    if [[ -z "$current" ]]; then new=$SVC; else new="$current:$SVC"; fi
    a shell settings put secure enabled_accessibility_services "$new"
  fi
  a shell settings put secure accessibility_enabled 1
}

# Removes only our entry from the colon-separated list, wherever it sits: first, middle, last or alone.
drop_service() {
  local current kept="" item
  current=$(current_services)
  local IFS=:
  for item in $current; do
    if [[ -n "$item" && "$item" != "$SVC" ]]; then kept="${kept:+$kept:}$item"; fi
  done
  if [[ -n "$kept" ]]; then
    a shell settings put secure enabled_accessibility_services "$kept"
  else
    a shell settings delete secure enabled_accessibility_services
  fi
}

# Captures the dump before matching: grep -q closing a pipe early would make dumpsys fail under pipefail.
bound() {
  local out
  out=$(a shell dumpsys accessibility) || return 1
  grep -q "Bound services:.*Backlight" <<< "$out"
}

sleep 3
for attempt in 1 2 3 4 5; do
  enable_service
  for _ in 1 2 3 4 5; do
    if bound; then echo "Installed; Backlight service is running."; exit 0; fi
    sleep 1
  done
  # Still not bound: drop our entry and add it back so the system retries the bind.
  drop_service
  sleep 1
done
enable_service
echo "Installed, but the accessibility service didn't start. Check: adb logcat | grep -iE 'Backlight|forbid bind'" >&2
exit 1

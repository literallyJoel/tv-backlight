#!/usr/bin/env bash
# TCL firmware ("TclAppBoot") refuses to start services for apps without its auto-start app-op,
# logging: forbid bind service ... reason = 'callee_does't_have_OP_AUTO_START_permission.'
#
# Sourced by tools/install-tv.sh when the TV reports manufacturer TCL. Uses that script's $PKG and
# its adb helper `a`.
platform_setup() {
  a shell appops set "$PKG" APP_AUTO_START allow 2>/dev/null || echo "note: APP_AUTO_START op not present on this firmware"
}

#!/usr/bin/env bash
# Build a signed release APK and publish it as a GitHub release. The TV's in-app updater reads the
# newest release, so this is how a new version reaches the TV.
#
#   tools/release.sh             test, build, sign, checksum, create the GitHub release
#   tools/release.sh --dry-run   everything except creating the release (prints the command it would run)
#
# Needs: a clean git tree; the commit pushed to a remote branch; a release keystore (tools/setup-signing.sh);
# and, for a real run, `gh` logged in with access to this repository.
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=/dev/null # gitignored, so not there to check
[[ -f .env ]] && { set -a; source .env; set +a; } # local settings, see .env.example
: "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK (in .env or the environment)}"
[[ -n "${JAVA_HOME:-}" ]] && export PATH="$JAVA_HOME/bin:$PATH" # apksigner is a java launcher

DRY_RUN=0
case "${1:-}" in
    "") ;;
    --dry-run) DRY_RUN=1 ;;
    -h|--help) sed -n '2,8p' "$0"; exit 0 ;;
    *) echo "usage: tools/release.sh [--dry-run]" >&2; exit 2 ;;
esac

BUILD_TOOLS=$ANDROID_HOME/build-tools/34.0.0
OUT=build/release

fail() { echo "release: $*" >&2; exit 1; }

# 1. A clean tree, so the release matches a commit exactly.
if [[ -n "$(git status --porcelain)" ]]; then
    git status --short >&2
    fail "the working tree has changes. Commit or stash them first."
fi

# 2. Version: the same description the Gradle build puts in the APK.
VERSION_CODE=$(git rev-list --count HEAD)
VERSION_NAME=$(git describe --tags --always)
[[ -n "$VERSION_NAME" ]] || VERSION_NAME=$VERSION_CODE
TAG="v${VERSION_NAME#v}"
echo "==> Version $VERSION_NAME (code $VERSION_CODE), release $TAG"

# Tagging first is the normal flow (the tag is what gives a readable version name), so an existing
# tag is fine as long as it marks this commit and hasn't been released already.
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null; then
    [[ "$(git rev-parse "$TAG^{commit}")" == "$(git rev-parse HEAD)" ]] || fail "tag $TAG exists on a different commit"
fi
if gh release view "$TAG" >/dev/null 2>&1; then fail "a GitHub release for $TAG already exists"; fi
if [[ -z "$(git branch -r --contains HEAD 2>/dev/null)" ]]; then
    msg="HEAD isn't on a remote branch yet. Push it first, so the release can point at it."
    if (( DRY_RUN )); then echo "warning: $msg" >&2; else fail "$msg"; fi
fi

# 3. Tests, then the signed release build (Gradle refuses to build release without a keystore).
echo "==> Unit tests"
./gradlew -q testDebugUnitTest
echo "==> Release build"
./gradlew -q assembleRelease
BUILT=app/build/outputs/apk/release/app-release.apk
[[ -f "$BUILT" ]] || fail "no release APK at $BUILT"

# 4. Name the APK by its version code (what the updater compares), and write its checksum.
mkdir -p "$OUT"
APK_NAME="tv-backlight-$VERSION_CODE.apk"
cp -f "$BUILT" "$OUT/$APK_NAME"
(
    cd "$OUT"
    sha256sum "$APK_NAME" > "$APK_NAME.sha256"
    sha256sum -c --quiet "$APK_NAME.sha256"
)
APK=$OUT/$APK_NAME
SHA=$OUT/$APK_NAME.sha256

# 5. The APK must carry this version code, verify, and use the recorded signing certificate.
# (captured first: grep -q ending a pipe early would make aapt2 fail under pipefail)
BADGING=$("$BUILD_TOOLS/aapt2" dump badging "$APK") || fail "aapt2 couldn't read the APK"
grep -Fq "versionCode='$VERSION_CODE'" <<< "$BADGING" || fail "the APK's versionCode isn't $VERSION_CODE"
"$BUILD_TOOLS/apksigner" verify --print-certs "$APK" > "$OUT/signer.txt" || fail "the APK signature doesn't verify"
CERT=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$OUT/signer.txt" | tr -d ':' | tr 'A-F' 'a-f')
EXPECTED=$(sed -n 's/^certSha256=//p' keystore.properties 2>/dev/null | tr -d '[:space:]' | tr 'A-F' 'a-f' || true)
if [[ -n "$EXPECTED" && "$EXPECTED" != "$CERT" ]]; then
    fail "the APK is signed with certificate $CERT, but keystore.properties expects $EXPECTED. Updates would not install over the TV app."
fi
echo "==> Signed with certificate SHA-256 $CERT${EXPECTED:+ (matches keystore.properties)}"

# 6. Release notes: commits since the previous tag.
NOTES=$(mktemp)
trap 'rm -f "$NOTES"' EXIT
PREV=$(git describe --tags --abbrev=0 HEAD^ 2>/dev/null || true) # the tag before this release
if [[ -n "$PREV" ]]; then RANGE="$PREV..HEAD"; else RANGE="HEAD"; fi
{
    echo "Build $VERSION_CODE ($VERSION_NAME)."
    echo
    if [[ -n "$PREV" ]]; then echo "Changes since $PREV:"; else echo "Changes:"; fi
    git log --no-merges --pretty='- %s (%h)' "$RANGE"
} > "$NOTES"

CMD=(gh release create "$TAG" "$APK" "$SHA" --target "$(git rev-parse HEAD)" --title "$TAG" --notes-file "$NOTES")

if (( DRY_RUN )); then
    echo "==> Dry run: nothing published."
    echo "APK:      $APK ($(du -h "$APK" | cut -f1))"
    echo "Checksum: $(cut -d' ' -f1 "$SHA")"
    echo "Would run:"
    printf '  %q' "${CMD[@]}"; echo
    echo "Notes:"
    sed 's/^/  /' "$NOTES"
    exit 0
fi

command -v gh >/dev/null || fail "gh is not installed"
gh auth status >/dev/null 2>&1 || fail "gh isn't logged in (run: gh auth login)"
echo "==> Creating release $TAG"
"${CMD[@]}"
echo "Released $TAG"

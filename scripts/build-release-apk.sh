#!/usr/bin/env bash
# Builds the signed release APK and puts it at build/outputs/ScrollixRelease.apk.
#
# Signing is read from androidApp/keystore.properties (storeFile, storePassword,
# keyAlias, keyPassword) together with `settings: android: signing:` in
# androidApp/module.yaml, so the build cannot silently produce an unsigned
# artifact: the script refuses to start without the keystore and verifies the
# signature of the APK it produced.
#
# Usage:
#   ./scripts/build-release-apk.sh              Build and stage the APK
#   ./scripts/build-release-apk.sh --install    ...then install it on the
#                                               connected device over adb

set -euo pipefail

. "$(dirname "$0")/lib-release.sh"
trap 'rm -f "$RELEASE_MARKER"' EXIT

usage() {
    sed -n '3,13p' "$0" | sed 's/^# \{0,1\}//'
}

install=0

case "${1:-}" in
    "") ;;
    --install) install=1 ;;
    -h|--help) usage; exit 0 ;;
    *) die "Unknown argument: $1 (try --help)" ;;
esac

require_project_files

[ -f "$RELEASE_ROOT/androidApp/keystore.properties" ] || die \
    "androidApp/keystore.properties is missing, so the release would be unsigned.
Create it with storeFile, storePassword, keyAlias and keyPassword, and enable
'settings: android: signing: enabled' in androidApp/module.yaml."

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"

[ -n "$sdk" ] || die "ANDROID_HOME or ANDROID_SDK_ROOT must point to an installed Android SDK."

cd "$RELEASE_ROOT"

info "Building the signed release APK"
./kotlin build -m androidApp -p android -v release

apk="$(pick_artifact -name '*release*.apk')"
[ -n "$apk" ] || die "The build produced no release APK; check the build output above."

build_tools="$(ls -d "$sdk"/build-tools/*/ 2>/dev/null | sort -V | tail -n 1)"

if [ -n "$build_tools" ] && [ -x "${build_tools}apksigner" ]; then
    "${build_tools}apksigner" verify "$apk" >/dev/null 2>&1 || die \
        "$apk is not signed. Check androidApp/keystore.properties and that
'settings: android: signing: enabled' is still set in androidApp/module.yaml."
    signer="$("${build_tools}apksigner" verify --print-certs "$apk" |
        sed -n 's/^V[0-9]* Signer: certificate DN: //p' | head -n 1)"
    info "Signed by: ${signer:-unknown}"
else
    printf 'warning: apksigner was not found under %s, skipping the signature check\n' \
        "$sdk/build-tools" >&2
fi

output="$RELEASE_ROOT/build/outputs/ScrollixRelease.apk"
mkdir -p "$(dirname "$output")"
cp "$apk" "$output"

checksum_file "$output"

info "APK: $output"
info "Size: $(du -h "$output" | cut -f 1)"

if [ "$install" = "1" ]; then
    command -v adb >/dev/null 2>&1 || die "adb is not on PATH."
    info "Installing on the connected device"
    adb install -r "$output"
    info "Launcher: adb shell monkey -p com.mrboomdev.scrollix 1"
fi

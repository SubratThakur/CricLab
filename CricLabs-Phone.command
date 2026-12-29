#!/bin/bash
# Mac helper for local Android development. No uploads, signing key exports or uninstalls.
set -euo pipefail
cd "$(dirname "$0")"
mode="${1:-}"
if [[ -z "$mode" ]]; then
    trap 'read -r -p "Press Return to close. " _ || true' EXIT
    printf '\nCricLabs  ·  Finish any live session on the phone first.\n\n'
    printf '1   Install the supplied APK\n2   Test, rebuild and update the phone\n3   Test and build only\n\n'
    read -r -p 'Choose 1, 2 or 3  ' choice
    case "$choice" in
        1) mode=install ;;
        2) mode=update ;;
        3) mode=build ;;
        *) echo "Nothing changed."; exit 1 ;;
    esac
fi
case "$mode" in
    build|install|update) ;;
    *) echo "Usage: ./CricLabs-Phone.command install [apk] | update | build"; exit 2 ;;
esac
if [[ "$mode" != build ]]; then
    sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
    adb="$sdk/platform-tools/adb"
    if [[ ! -x "$adb" ]]; then
        adb="$(command -v adb || true)"
        [[ -n "$adb" ]] || { echo "Install Android SDK Platform-Tools from Android Studio's SDK Manager."; exit 1; }
    fi
    target=(-d)
    if [[ -n "${ANDROID_SERIAL:-}" ]]; then target=(-s "$ANDROID_SERIAL"); fi
    if ! "$adb" "${target[@]}" get-state 2>/dev/null | grep -qx device; then
        echo "Connect one unlocked Android phone with a data cable. Enable USB debugging and accept the prompt."
        echo "If several phones are connected, set ANDROID_SERIAL to the device ID."
        "$adb" devices -l
        exit 1
    fi
    echo "Target: $("$adb" "${target[@]}" shell getprop ro.product.model)"
fi
if [[ "$mode" == install ]]; then
    apk="${2:-$PWD/../CricLabs-0.23.0.apk}"
    [[ -s "$apk" ]] || { echo "APK missing. Put CricLabs-0.23.0.apk beside the NetPractice folder or choose option 2."; exit 1; }
else
    export OUT="${OUT:-$PWD/build}"
    bash ./build-offline.sh test
    bash ./build-offline.sh
    apk="$OUT/NetPractice.apk"
    if [[ "$mode" == build ]]; then echo "Built $apk"; exit 0; fi
fi
if ! "$adb" "${target[@]}" install -r "$apk"; then
    echo "Update failed. Keep the installed app. A signing mismatch requires the original signing key."
    exit 1
fi
"$adb" "${target[@]}" shell am start -W -n org.netpractice.app/.MainActivity
echo "CricLabs installed. This installer never clears sessions."

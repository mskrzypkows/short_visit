#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-social-focus-emulator}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
apk_path="$(dirname -- "$script_dir")/app/build/outputs/apk/debug/app-debug.apk"

if [[ ! -f "$apk_path" ]]; then
    printf 'APK not found. Build it first: %s\n' "$apk_path" >&2
    exit 1
fi

running="$(docker container inspect --format '{{.State.Running}}' "$container_name")"
if [[ "$running" != true ]]; then
    printf 'Emulator container is stopped: %s\n' "$container_name" >&2
    exit 1
fi

printf 'Installing Social Focus in %s...\n' "$container_name"
docker exec -i "$container_name" sh -eu -c '
    apk="$(mktemp --suffix=.apk /tmp/social-focus.XXXXXX)"
    trap "rm -f -- \"\$apk\"" EXIT
    cat > "$apk"
    adb install -r "$apk"
    adb shell am force-stop com.socialwrapper.focus
    adb shell am start -W -n com.socialwrapper.focus/.MainActivity
' < "$apk_path"

#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-${ANDROID17_CONTAINER_NAME:-social-focus-emulator-android17}}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
apk_path="$(dirname -- "$script_dir")/app/build/outputs/apk/release/short-visit.apk"

if [[ ! -f "$apk_path" ]]; then
    printf 'APK not found. Build it first: %s\n' "$apk_path" >&2
    exit 1
fi

running="$(docker container inspect --format '{{.State.Running}}' "$container_name")"
if [[ "$running" != true ]]; then
    printf 'Emulator container is stopped: %s\n' "$container_name" >&2
    exit 1
fi

launch_args=()
case "${2:-}" in
    '') ;;
    --reset-daily-usage) launch_args=(--ez resetDailyUsage true) ;;
    *) echo "Unknown reinstall option: $2" >&2; exit 1 ;;
esac

printf 'Waiting for Android in %s...\n' "$container_name"
if ! docker exec "$container_name" timeout 600 sh -ec '
    adb wait-for-device
    until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do
        sleep 2
    done
'; then
    docker logs --tail 40 "$container_name" >&2 || true
    echo "Android did not finish booting in $container_name." >&2
    exit 1
fi

printf 'Installing Short Visit in %s...\n' "$container_name"
docker exec -i "$container_name" sh -eu -c '
    apk="$(mktemp --suffix=.apk /tmp/social-focus.XXXXXX)"
    trap "rm -f -- \"\$apk\"" EXIT
    cat > "$apk"
    adb install -r "$apk"
    adb shell am force-stop com.socialwrapper.focus
    adb shell am start -W -n com.socialwrapper.focus/.MainActivity "$@"
' sh "${launch_args[@]}" < "$apk_path"

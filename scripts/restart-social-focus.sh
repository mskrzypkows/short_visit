#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-social-focus-emulator}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
apk_path="$(dirname -- "$script_dir")/app/build/outputs/apk/debug/app-debug.apk"

if ! docker container inspect "$container_name" >/dev/null 2>&1; then
    printf 'Container not found: %s\n' "$container_name" >&2
    exit 1
fi

if [[ ! -f "$apk_path" ]]; then
    printf 'APK not found. Build it first: %s\n' "$apk_path" >&2
    exit 1
fi

docker cp "$apk_path" "$container_name:/tmp/social-focus.apk" >/dev/null

printf 'Restarting %s...\n' "$container_name"
docker exec "$container_name" sh -lc '
    pkill -x Xvfb 2>/dev/null || true
    pkill -x openbox 2>/dev/null || true
    sleep 1
    rm -f /tmp/.X0-lock /tmp/.X11-unix/X0
'
docker restart "$container_name" >/dev/null

printf 'Waiting for Android to finish booting...\n'
docker exec "$container_name" sh -lc '
    set -e
    timeout 300 adb wait-for-device
    attempt=0
    while [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" != "1" ]; do
        attempt=$((attempt + 1))
        if [ "$attempt" -ge 150 ]; then
            echo "Android did not finish booting within five minutes." >&2
            exit 1
        fi
        sleep 2
    done
    adb install -r /tmp/social-focus.apk
    adb shell am start -W -n com.socialwrapper.focus/.MainActivity --ez resetDailyUsage true
'

host_port="$(docker port "$container_name" 6080/tcp | head -n 1 | awk -F: '{print $NF}')"
printf 'Daily usage reset. Open http://localhost:%s/vnc.html?autoconnect=true&resize=remote to use the app.\n' "${host_port:-6080}"

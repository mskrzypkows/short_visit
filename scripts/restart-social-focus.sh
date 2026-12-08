#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-${ANDROID17_CONTAINER_NAME:-social-focus-emulator-android17}}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
apk_path="$(dirname -- "$script_dir")/app/build/outputs/apk/release/app-release.apk"

if ! docker container inspect "$container_name" >/dev/null 2>&1; then
    printf 'Container not found: %s\n' "$container_name" >&2
    exit 1
fi

if [[ ! -f "$apk_path" ]]; then
    printf 'APK not found. Build it first: %s\n' "$apk_path" >&2
    exit 1
fi

running="$(docker container inspect --format '{{.State.Running}}' "$container_name")"
if [[ "$running" == true ]]; then
    printf 'Restarting %s...\n' "$container_name"
    # The legacy docker-android image leaves X11 sockets behind on restart.
    if docker exec "$container_name" test -d /home/androidusr/docker-android; then
        docker exec "$container_name" sh -ec '
            pkill -x Xvfb || true
            pkill -x openbox || true
            sleep 1
            rm -f /tmp/.X0-lock /tmp/.X11-unix/X0
        '
    fi
    docker restart -t 45 "$container_name" >/dev/null
else
    docker start "$container_name" >/dev/null
fi

"$script_dir/reinstall-social-focus.sh" "$container_name" --reset-daily-usage

host_port="$(docker port "$container_name" 6080/tcp | head -n 1 | awk -F: '{print $NF}')"
printf 'Daily usage reset. Open http://localhost:%s/vnc.html?autoconnect=true&resize=remote to use the app.\n' "${host_port:-6080}"

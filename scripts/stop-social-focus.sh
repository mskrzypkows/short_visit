#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-${ANDROID17_CONTAINER_NAME:-social-focus-emulator-android17}}"

running="$(docker container inspect --format '{{.State.Running}}' -- "$container_name")"
if [[ "$running" == true ]]; then
    docker stop -t 45 -- "$container_name" >/dev/null
    printf 'Stopped %s.\n' "$container_name"
else
    printf 'Container is already stopped: %s\n' "$container_name"
fi

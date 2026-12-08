#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-${ANDROID17_CONTAINER_NAME:-social-focus-emulator-android17}}"
emulator_image="${ANDROID17_IMAGE_NAME:-social-focus-android17:local}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(dirname -- "$script_dir")"

cd "$repo_dir"
"$script_dir/build-social-focus.sh"

echo "Building emulator image: $emulator_image"
docker build -f docker/android17-emulator.Dockerfile -t "$emulator_image" .

if docker container inspect "$container_name" >/dev/null 2>&1; then
    echo "Replacing emulator container: $container_name"
    if [[ "$(docker container inspect --format '{{.State.Running}}' "$container_name")" == true ]]; then
        # Older images can leave the entrypoint waiting for a device that never booted.
        docker exec "$container_name" timeout 5 adb emu kill >/dev/null 2>&1 || true
        docker stop -t 45 "$container_name" >/dev/null
    fi
    docker rm "$container_name" >/dev/null
fi

echo 'Starting the rebuilt Android 17 emulator and installing the APK...'
ANDROID17_IMAGE_NAME="$emulator_image" \
ANDROID17_CONTAINER_NAME="$container_name" \
ANDROID17_SKIP_BUILD=1 \
    "$script_dir/start-android17-emulator.sh"

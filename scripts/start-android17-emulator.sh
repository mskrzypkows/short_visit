#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(dirname -- "$script_dir")"
image_name="${ANDROID17_IMAGE_NAME:-social-focus-android17:local}"
container_name="${ANDROID17_CONTAINER_NAME:-social-focus-emulator-android17}"
host_port="${ANDROID17_WEB_PORT:-6081}"
apk_path="$repo_dir/app/build/outputs/apk/release/app-release.apk"

if ! docker info >/dev/null 2>&1; then
    echo 'Docker/Podman is unavailable.' >&2
    exit 1
fi

if docker container inspect "$container_name" >/dev/null 2>&1; then
    echo "Container already exists: $container_name" >&2
    echo "Use scripts/restart-social-focus.sh $container_name to restart it." >&2
    exit 1
fi

if [[ ! -f "$apk_path" ]]; then
    echo "APK not found. Build it first: $apk_path" >&2
    exit 1
fi

cd "$repo_dir"
if [[ "${ANDROID17_SKIP_BUILD:-0}" != "1" ]]; then
    docker build -f docker/android17-emulator.Dockerfile -t "$image_name" .
fi

# Older emulator images do not take the volume lock used by the entrypoint.
volume_users="$(docker ps --filter volume=social-focus-android17-data --format '{{.Names}}')"
if [[ -n "$volume_users" ]]; then
    echo "Android data volume is in use by: $volume_users" >&2
    exit 1
fi

docker run -d \
    --name "$container_name" \
    --device /dev/kvm \
    --publish "127.0.0.1:${host_port}:6080" \
    --volume social-focus-android17-data:/root/.android \
    --env "NOVNC_HOST_PORT=${host_port}" \
    "$image_name" >/dev/null

"$script_dir/reinstall-social-focus.sh" "$container_name" --reset-daily-usage

echo "Open http://localhost:${host_port}/vnc.html?autoconnect=true&resize=remote"

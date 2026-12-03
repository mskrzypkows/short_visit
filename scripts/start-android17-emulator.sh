#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(dirname -- "$script_dir")"
image_name="${ANDROID17_IMAGE_NAME:-social-focus-android17:local}"
container_name="${ANDROID17_CONTAINER_NAME:-social-focus-emulator-android17}"
host_port="${ANDROID17_WEB_PORT:-6081}"
apk_path="$repo_dir/app/build/outputs/apk/debug/app-debug.apk"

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

docker volume create social-focus-android17-data >/dev/null
docker run -d \
    --name "$container_name" \
    --device /dev/kvm \
    --publish "127.0.0.1:${host_port}:6080" \
    --volume social-focus-android17-data:/root/.android \
    --env "NOVNC_HOST_PORT=${host_port}" \
    "$image_name" >/dev/null

echo 'Waiting for Android 17 to boot...'
attempt=0
until docker logs "$container_name" 2>&1 | grep -q 'Android 17 emulator is ready'; do
    if ! docker container inspect "$container_name" >/dev/null 2>&1; then
        echo "Emulator container exited. Check logs with: docker logs $container_name" >&2
        exit 1
    fi
    attempt=$((attempt + 1))
    if [[ "$attempt" -ge 330 ]]; then
        echo "Timed out waiting for Android 17. Check logs with: docker logs $container_name" >&2
        exit 1
    fi
    sleep 2
done

docker cp "$apk_path" "$container_name:/tmp/social-focus.apk" >/dev/null
docker exec "$container_name" adb install -r /tmp/social-focus.apk
docker exec "$container_name" adb shell am start -W \
    -n com.socialwrapper.focus/.MainActivity \
    --ez resetDailyUsage true

echo "Open http://localhost:${host_port}/vnc.html?autoconnect=true&resize=remote"

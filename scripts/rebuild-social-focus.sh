#!/usr/bin/env bash
set -euo pipefail

container_name="${1:-social-focus-emulator-android17}"
build_image="${ANDROID_BUILD_IMAGE:-localhost/social-focus-android-builder:local}"
emulator_image="${ANDROID17_IMAGE_NAME:-social-focus-android17:local}"
gradle_cache_volume="${ANDROID_GRADLE_CACHE_VOLUME:-social-focus-gradle-cache}"
android_home_volume="${ANDROID_SDK_USER_VOLUME:-social-focus-android-home}"
aapt2_path="${ANDROID_AAPT2_PATH:-/opt/android-sdk-linux/build-tools/35.0.0/aapt2}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(dirname -- "$script_dir")"

if ! docker image inspect "$build_image" >/dev/null 2>&1; then
    echo "Android build image not found locally: $build_image" >&2
    exit 1
fi

if ! docker volume inspect "$gradle_cache_volume" >/dev/null 2>&1; then
    echo "Gradle cache volume not found locally: $gradle_cache_volume" >&2
    echo 'Create/populate the Gradle cache before using this offline rebuild script.' >&2
    exit 1
fi

if ! docker volume inspect "$android_home_volume" >/dev/null 2>&1; then
    echo "Android signing-key volume not found locally: $android_home_volume" >&2
    echo 'The volume is needed to keep the APK signing key stable across builds.' >&2
    exit 1
fi

cd "$repo_dir"
echo 'Building debug and release APKs offline...'
docker run --rm --pull=never \
    -v "$repo_dir:/workspace" \
    -v "$gradle_cache_volume:/root/.gradle" \
    -v "$android_home_volume:/root/.android" \
    -w /workspace \
    --network=none \
    "$build_image" \
    gradle --offline --no-daemon \
        "-Pandroid.aapt2FromMavenOverride=$aapt2_path" \
        assembleDebug assembleRelease

echo "Building emulator image: $emulator_image"
docker build -f docker/android17-emulator.Dockerfile -t "$emulator_image" .

if docker container inspect "$container_name" >/dev/null 2>&1; then
    echo "Replacing emulator container: $container_name"
    docker rm -f "$container_name" >/dev/null
fi

echo 'Starting the rebuilt Android 17 emulator and installing the APK...'
ANDROID17_IMAGE_NAME="$emulator_image" \
ANDROID17_CONTAINER_NAME="$container_name" \
ANDROID17_SKIP_BUILD=1 \
    "$script_dir/start-android17-emulator.sh"

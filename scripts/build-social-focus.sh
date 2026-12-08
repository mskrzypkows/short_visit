#!/usr/bin/env bash
set -euo pipefail

build_image="${ANDROID_BUILD_IMAGE:-localhost/social-focus-android-builder:local}"
gradle_cache_volume="${ANDROID_GRADLE_CACHE_VOLUME:-social-focus-gradle-cache}"
android_home_volume="${ANDROID_SDK_USER_VOLUME:-social-focus-android-home}"
build_tools_dir="${ANDROID_BUILD_TOOLS_DIR:-/opt/android-sdk-linux/build-tools/36.0.0}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(dirname -- "$script_dir")"

if ! docker volume inspect "$android_home_volume" >/dev/null 2>&1; then
    echo "Creating signing-key volume $android_home_volume. A new release key will be generated." >&2
    echo 'Restore the previous volume instead if earlier releases are installed on devices.' >&2
fi

cd "$repo_dir"
echo "Building the Android builder image: $build_image"
docker build -f docker/android-build.Dockerfile -t "$build_image" docker

echo 'Building the release APK...'
docker run --rm \
    -v "$repo_dir:/workspace" \
    -v "$gradle_cache_volume:/root/.gradle" \
    -v "$android_home_volume:/root/.android" \
    -w /workspace \
    "$build_image" \
    bash -eu -c '
        key_dir=/root/.android/short-visit-release
        (
            flock -x 9
            if [[ ! -d "$key_dir" ]]; then
                umask 077
                temp_dir=$(mktemp -d /root/.android/short-visit-release.XXXXXXXX)
                trap "rm -rf -- \"$temp_dir\"" EXIT
                openssl rand -hex 32 > "$temp_dir/password"
                keytool -genkeypair -storetype PKCS12 -keystore "$temp_dir/release.p12" \
                    -storepass:file "$temp_dir/password" -alias short-visit \
                    -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Short Visit"
                mv "$temp_dir" "$key_dir"
            fi
        ) 9>/root/.android/short-visit-release.lock

        gradle --no-daemon "-PshortVisitSigningDir=$key_dir" assembleRelease "${@:2}"
        apk=app/build/outputs/apk/release/app-release.apk
        "$1/apksigner" verify --verbose "$apk"
    ' bash "$build_tools_dir" "$@"

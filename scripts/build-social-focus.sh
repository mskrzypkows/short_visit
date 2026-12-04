#!/usr/bin/env bash
set -euo pipefail

build_image="${ANDROID_BUILD_IMAGE:-localhost/social-focus-android-builder:local}"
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

        gradle --offline --no-daemon "-Pandroid.aapt2FromMavenOverride=$1" \
            "-PshortVisitSigningDir=$key_dir" assembleDebug assembleRelease
        apk=app/build/outputs/apk/release/app-release.apk
        "$(dirname "$1")/apksigner" verify --verbose "$apk"
    ' bash "$aapt2_path"

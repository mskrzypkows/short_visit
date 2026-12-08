#!/usr/bin/env bash
set -euo pipefail

image_name="${ANDROID17_IMAGE_NAME:-social-focus-android17:local}"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
apk_dir="$(dirname -- "$script_dir")/app/build/outputs/apk"
app_apk="$apk_dir/release/app-release.apk"
test_apk="$apk_dir/androidTest/release/app-release-androidTest.apk"

if [[ ! -f "$app_apk" || ! -f "$test_apk" ]]; then
    printf '%s\n' 'Build the APKs first with ./scripts/build-social-focus.sh assembleReleaseAndroidTest.' >&2
    exit 1
fi

printf '%s\n' 'Starting a dedicated headless Android 17 test emulator...'
container_id="$(docker run --detach --rm --pull=never --name social-focus-test-emulator \
    --device /dev/kvm --network none --entrypoint /bin/bash "$image_name" -ec '
        mkdir -p "$ANDROID_AVD_HOME"
        printf "no\n" | avdmanager create avd --name "$ANDROID_AVD_NAME" \
            --package "$ANDROID_SYSTEM_IMAGE" --device pixel_6
        # Older SDK tools can write android-0 for the versioned Android 17 target.
        sdk_target="${ANDROID_SYSTEM_IMAGE#system-images;}"
        sed -i "s/^target=.*/target=${sdk_target%%;*}/" "$ANDROID_AVD_HOME/$ANDROID_AVD_NAME.ini"
        exec emulator -avd "$ANDROID_AVD_NAME" -no-window -no-audio -no-snapshot \
            -no-boot-anim -accel on -gpu software
    ')"
trap 'docker stop --time 5 "$container_id" >/dev/null 2>&1 || true' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if ! docker exec "$container_id" timeout 300 sh -eu -c '
    adb wait-for-device
    while [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" != 1 ]; do
        sleep 2
    done
'; then
    printf '%s\n' 'The test emulator did not finish booting.' >&2
    docker logs --tail 60 "$container_id" >&2 || true
    exit 1
fi

docker cp "$app_apk" "$container_id:/tmp/social-focus.apk"
docker cp "$test_apk" "$container_id:/tmp/social-focus-tests.apk"
docker exec "$container_id" adb install /tmp/social-focus.apk
docker exec "$container_id" adb install -t /tmp/social-focus-tests.apk

output="$(docker exec "$container_id" adb shell am instrument -w -r \
    com.socialwrapper.focus.test/android.test.InstrumentationTestRunner)"
printf '%s\n' "$output"
if ! printf '%s\n' "$output" | awk '
    { sub(/\r$/, "") }
    /^INSTRUMENTATION_STATUS_CODE: 0$/ { passed = 1 }
    /^INSTRUMENTATION_STATUS_CODE: -/ { failed = 1 }
    /^INSTRUMENTATION_CODE: -1$/ { finished = 1 }
    END { exit !(passed && !failed && finished) }
'; then
    docker exec "$container_id" adb logcat -d -b crash -t 80 >&2 || true
    exit 1
fi

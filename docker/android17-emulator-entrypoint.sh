#!/usr/bin/env bash
set -euo pipefail

display="${DISPLAY:-:0}"
avd_name="${ANDROID_AVD_NAME:-social-focus-android17}"
system_image="${ANDROID_SYSTEM_IMAGE:-system-images;android-37.0;google_apis_playstore_ps16k;x86_64}"

mkdir -p "$ANDROID_AVD_HOME" /tmp/.X11-unix

if ! avdmanager list avd | grep -Fq "Name: $avd_name"; then
    printf 'no\n' | avdmanager create avd \
        --name "$avd_name" \
        --package "$system_image" \
        --device pixel_6 \
        --force
fi

Xvfb "$display" -screen 0 1080x1920x24 -ac +extension GLX +render -noreset &
xvfb_pid=$!
for attempt in $(seq 1 30); do
    if [ -S /tmp/.X11-unix/X0 ]; then
        break
    fi
    sleep 1
done
openbox >/tmp/openbox.log 2>&1 &
openbox_pid=$!
x11vnc -display "$display" -forever -shared -nopw -rfbport 5900 -listen 127.0.0.1 >/tmp/x11vnc.log 2>&1 &
x11vnc_pid=$!
websockify --web=/usr/share/novnc 6080 127.0.0.1:5900 >/tmp/websockify.log 2>&1 &
websockify_pid=$!

emulator -avd "$avd_name" \
    -accel on \
    -gpu swiftshader_indirect \
    -no-audio \
    -no-boot-anim \
    -no-snapshot &
emulator_pid=$!

cleanup() {
    kill "$emulator_pid" "$websockify_pid" "$x11vnc_pid" "$openbox_pid" "$xvfb_pid" 2>/dev/null || true
}
trap cleanup EXIT INT TERM

adb wait-for-device
for attempt in $(seq 1 300); do
    if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
        break
    fi
    if [ "$attempt" -eq 300 ]; then
        echo 'Android did not finish booting within ten minutes.' >&2
        exit 1
    fi
    sleep 2
done

echo "Android 17 emulator is ready at http://localhost:${NOVNC_HOST_PORT:-6081}/vnc.html?autoconnect=true&resize=remote"
wait "$emulator_pid"

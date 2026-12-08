#!/usr/bin/env bash
set -euo pipefail

display="${DISPLAY:-:0}"
avd_name="${ANDROID_AVD_NAME:-social-focus-android17}"
system_image="${ANDROID_SYSTEM_IMAGE:-system-images;android-37.0;google_apis_playstore_ps16k;x86_64}"

mkdir -p "$ANDROID_AVD_HOME" /tmp/.X11-unix

# Keep this lock for the lifetime of the emulator. Kernel locks are released
# even when a container is killed. Emulator PID files can survive in the volume.
exec 9>"$ANDROID_AVD_HOME/$avd_name.container.lock"
if ! flock -n 9; then
    echo "Another container is using the Android virtual device $avd_name." >&2
    exit 1
fi

avd_dir="$ANDROID_AVD_HOME/$avd_name.avd"
avd_ini="$ANDROID_AVD_HOME/$avd_name.ini"
if [[ ! -e "$avd_ini" && ! -d "$avd_dir" ]]; then
    printf 'no\n' | avdmanager create avd \
        --name "$avd_name" \
        --package "$system_image" \
        --device pixel_6
fi

# avdmanager can write android-0 for versioned platforms such as android-37.0.
sdk_target="${system_image#system-images;}"
sed -i "s/^target=android-0$/target=${sdk_target%%;*}/" "$avd_ini"
rm -f -- "$avd_dir/hardware-qemu.ini.lock" "$avd_dir/multiinstance.lock"

# This container owns its X server and /tmp. A stopped container keeps /tmp
# across starts, including sockets left behind by a previous Xvfb process.
display_number="${display#:}"
rm -f -- "/tmp/.X${display_number}-lock" "/tmp/.X11-unix/X${display_number}"
Xvfb "$display" -screen 0 1080x1920x24 -ac +extension GLX +render -noreset &
xvfb_pid=$!
deadline=$((SECONDS + 30))
until xwininfo -display "$display" -root >/dev/null 2>&1; do
    if ! kill -0 "$xvfb_pid" 2>/dev/null || (( SECONDS >= deadline )); then
        echo "Xvfb failed to open display $display." >&2
        exit 1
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
    if kill -0 "$emulator_pid" 2>/dev/null; then
        timeout 5 adb emu kill >/dev/null 2>&1 || kill "$emulator_pid" 2>/dev/null || true
        wait "$emulator_pid" || true
    fi
    kill "$websockify_pid" "$x11vnc_pid" "$openbox_pid" "$xvfb_pid" 2>/dev/null || true
}
trap cleanup EXIT
trap 'exit 0' INT TERM

deadline=$((SECONDS + 600))
while (( SECONDS < deadline )); do
    for pid in "$emulator_pid" "$xvfb_pid" "$x11vnc_pid" "$websockify_pid"; do
        if ! kill -0 "$pid" 2>/dev/null; then
            echo "An emulator or display process exited before Android was ready." >&2
            exit 1
        fi
    done
    if [ "$(timeout 3 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
        echo "Android 17 emulator is ready at http://localhost:${NOVNC_HOST_PORT:-6081}/vnc.html?autoconnect=true&resize=remote"
        wait "$emulator_pid"
        exit $?
    fi
    sleep 2
done

echo "Android did not finish booting within ten minutes." >&2
exit 1

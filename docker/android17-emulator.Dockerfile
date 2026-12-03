FROM ghcr.io/cirruslabs/android-sdk:36

USER root

ENV ANDROID_HOME=/opt/android-sdk-linux \
    ANDROID_SDK_ROOT=/opt/android-sdk-linux \
    ANDROID_AVD_HOME=/root/.android/avd \
    ANDROID_SYSTEM_IMAGE="system-images;android-37.0;google_apis_playstore_ps16k;x86_64" \
    ANDROID_AVD_NAME=social-focus-android17 \
    DISPLAY=:0

RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        openbox \
        novnc \
        websockify \
        x11vnc \
        xvfb \
    && rm -rf /var/lib/apt/lists/*

RUN sdkmanager \
        "platform-tools" \
        "emulator" \
        "${ANDROID_SYSTEM_IMAGE}" \
    && rm -rf /root/.android/cache

COPY docker/android17-emulator-entrypoint.sh /usr/local/bin/android17-emulator-entrypoint
RUN chmod 0755 /usr/local/bin/android17-emulator-entrypoint

EXPOSE 6080
ENTRYPOINT ["/usr/local/bin/android17-emulator-entrypoint"]

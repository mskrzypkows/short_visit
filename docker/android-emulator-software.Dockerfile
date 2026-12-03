FROM docker.io/budtmo/docker-android:emulator_14.0

COPY emulator.py /home/androidusr/docker-android/cli/src/device/emulator.py

ENV ANDROID_I_WANT_MY_TCG=yes

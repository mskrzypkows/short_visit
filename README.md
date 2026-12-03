# Social Focus

Social Focus is an Android app that opens X, Facebook, and Instagram in a standalone WebView. It keeps separate site tabs in one app and applies a shared daily feed-scroll allowance and foreground-use timer.

## Defaults

- 25 viewport heights of downward feed scrolling per day across all three sites
- 30 minutes per day while the app is in the foreground
- Search, Explore, Trends, and recommendations hidden where the site exposes matching page elements
- Video posts and feeds hidden by default on X and Facebook, with a separate default-on setting to block vertical scrolling in full-screen video feeds

The scroll counter measures downward movement in viewport heights. Scrolling back up does not add to the counter. Both limits and filter settings are stored on the device and reset at local midnight, except filter preferences and limit settings, which remain saved.

## Code structure

- `MainActivity` wires the screen and lifecycle together.
- `SocialBrowser` configures the WebView, external-link handling, feed filters, and scroll bridge.
- `UsageManager` owns daily usage, limits, persistence, and foreground timing.
- `SettingsPanel` builds the settings UI, while `SocialPreferences` reads and writes saved site and filter options.
- `MenuIconDrawable` draws the menu icons.

## Build in a cached Docker image

This repository does not include an Android SDK or Gradle wrapper. To build without downloading anything, use an Android SDK image that is already cached locally. The container needs JDK 17, Android SDK platform 35, build tools, and Gradle 8.11.1 or newer compatible with Android Gradle Plugin 8.9.2.

```sh
docker run --rm --pull=never \
  -v "$PWD:/workspace" \
  -w /workspace \
  --network=none \
  "$ANDROID_BUILD_IMAGE" \
  gradle --offline --no-daemon assembleDebug
```

Set `ANDROID_BUILD_IMAGE` to the name or ID of a suitable image that is already present locally. The build will fail in offline mode if the image's Gradle cache does not contain the Android Gradle Plugin and its dependencies.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To install the existing APK and relaunch Social Focus inside the running emulator, run:

```sh
./scripts/reinstall-social-focus.sh
```

The script defaults to `social-focus-emulator`. Pass a container name as the first argument to choose a different target. The reinstall preserves app data and daily usage.

To rebuild the APK and install it by restarting the running Android 17 emulator, run:

```sh
./scripts/rebuild-social-focus.sh
```

The script uses `localhost/social-focus-android-builder:local` by default; override it with `ANDROID_BUILD_IMAGE` if needed. It defaults to the `social-focus-emulator` container. Pass a different container name as the first argument if needed. It resets daily usage when it launches the app.

## Android 17 emulator in Docker

Build and launch an interactive Android 17 emulator with:

```sh
./scripts/start-android17-emulator.sh
```

The image is built from the already-pulled `ghcr.io/cirruslabs/android-sdk:36` base. Its Dockerfile installs the Android 17 API 37.0 Google Play system image and the VNC packages, then exposes noVNC on `http://localhost:6081`. The container receives `/dev/kvm` for CPU acceleration; rendering uses software graphics. The browser port is bound to localhost, and the script does not use `--privileged` or mount host files. It does not accept Android SDK licenses automatically; if Google requires a license that is not already present in the base image, the build will stop for manual handling.

The first build needs network access from Docker to fetch Ubuntu packages and Google SDK components and to accept the Android SDK licenses. Android data, including the emulator's app and account state, persists in the `social-focus-android17-data` volume. To restart the emulator and reset the app's daily usage, run:

```sh
./scripts/restart-social-focus.sh social-focus-emulator-android17
```

To inspect the image contents before building, review `docker/android17-emulator.Dockerfile` and `docker/android17-emulator-entrypoint.sh`.

# Short Visit

Short Visit is an Android app that opens X, Facebook, and Instagram in a standalone WebView. Each service has its own content filters, feed-scroll allowance, and foreground-use timer. Open a service and choose **Menu → Settings** to edit its limits and filters. **App color scheme** applies across all services. Choose **Light**, **Dark**, or **Follow system** (the default).

## Defaults

- 25 viewport heights of downward feed scrolling per service every hour by default
- 30 minutes of foreground browsing per service per day
- Search, Explore, Trends, and recommendations hidden where the site exposes matching page elements
- Video posts and feeds hidden by default on X and Facebook, with a separate default-on setting to block vertical scrolling in full-screen video feeds

The scroll counter measures downward movement in viewport heights. Scrolling back up does not add to the counter. Each service’s scroll allowance renews at its chosen interval, starting when that service’s budget is first opened. Browsing time resets at local midnight. Settings and usage are saved on the device.

## Code structure

- `SocialFocusActivity` wires the screen and lifecycle together for both builds.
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

## Capture WebView test snapshots

The `assembleDebug` APK includes snapshot capture under the usual **Short Visit** app name and
package. Reinstall it in place with `adb install -r app/build/outputs/apk/debug/app-debug.apk` or
the emulator reinstall script below. An update signed with the same key preserves app data and sign-ins.
The `assembleRelease` build excludes the capture action and script.

Open the X, Facebook, or Instagram page you want to test, wait for the desired content to appear,
and select **Menu → Capture test snapshot**. On Android 6–9, grant storage permission when prompted.
Find the resulting `short-visit-*.json` file in **Downloads**.

Each file contains sanitized rendered HTML, the service hostname and normalized path, viewport,
scroll position, capture time, and WebView version when available. Captures replace post text and
omit page scripts, media URLs, form values, and browser storage. They retain structural attributes
such as site-provided test IDs. Use dedicated test accounts for captures you plan to share.

## Run the video filtering regression tests

With an Android emulator or device connected to ADB, run:

```sh
gradle :app:connectedDebugAndroidTest
```

The tests replay saved Facebook and X home feeds in the Android WebView with network loading disabled.
They check that **Hide all videos** hides a Facebook inline player and whole X video posts, keeps
ordinary X posts visible, and restores the hidden content when switched off. The tests use isolated
preferences and run without sign-ins.

For offline Docker builds, use `assembleDebug assembleDebugAndroidTest` in the same builder as
above, then run:

```sh
./scripts/test-social-focus.sh
```

The script starts a headless `social-focus-test-emulator` container from the local Android 17 image,
waits for Android to boot, runs the tests offline, and removes the container. It uses
`social-focus-android17:local` by default. Set `ANDROID17_IMAGE_NAME` to use another locally built
image, or build the default with
`docker build -f docker/android17-emulator.Dockerfile -t social-focus-android17:local .`.
The script returns a nonzero exit code if a test fails.

## Emulator workflows

To install the existing APK and relaunch Short Visit inside the running emulator, run:

```sh
./scripts/reinstall-social-focus.sh
```

The script defaults to `social-focus-emulator`. Pass a container name as the first argument to choose a different target. The reinstall preserves app data and daily usage.

To build both debug and release APKs and install the debug APK on the Android 17 emulator, run:

```sh
./scripts/rebuild-social-focus.sh
```

The unsigned release APK is written to `app/build/outputs/apk/release/app-release-unsigned.apk`.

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

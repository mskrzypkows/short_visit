<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Short Visit icon" width="128">
</p>

# Short Visit

Short Visit is an Android app that opens X, Facebook, Instagram, and LinkedIn in a standalone WebView. Each service has its own content filters, feed-scroll allowance, and foreground-use timer. Open a service and choose **Menu → Settings** to edit its limits and filters. Under **Advanced settings**, **App color scheme** applies across all services. Choose **Light**, **Dark**, or **Follow system** (the default).

Use **Reset [service] settings** in that service’s settings to restore its default limits and filters.

## Screenshots

<p align="center">
  <img src="docs/screenshots/x-feed.jpg" alt="X feed with the remaining browsing time and feed screens shown at the top" width="230">
  <img src="docs/screenshots/service-menu.jpg" alt="Menu for switching between X, Facebook, Instagram, and LinkedIn or opening Settings" width="230">
  <img src="docs/screenshots/x-settings.jpg" alt="X settings showing feed limits, daily browsing time, and content filters" width="230">
</p>

## Installation

Short Visit requires Android 6.0 or newer.

1. On your phone, open the [latest release](https://github.com/mskrzypkows/short_visit/releases/latest)
   and download `short-visit.apk`.
2. Open the downloaded file. Android asks you to allow installation from this source.
   Tap **Settings**, turn on **Allow from this source** for your browser or file manager, and go back.
   On Android 6–7, enable **Unknown sources** in **Settings → Security** instead.
3. Tap **Install**.

Short Visit checks for updates on GitHub when opened, at most once every 24 hours. You can also
choose **Menu → Settings → Check for updates** at any time. When an update is available, tap
**Download APK**, open the downloaded file, and confirm the update in Android. Your settings and
usage are kept. Use the installation steps above to install the first release with update checking.

## Defaults

- 50 screens of downward feed scrolling per service, resetting every hour
- 25 minutes of foreground browsing per service per day
- Search, Explore, and videos are visible where available
- The **Hide Trends and recommendations** setting is available only on X and is off by default
- Scrolling in full-screen video feeds is blocked
- Recognized Instagram **Use the app** and **Open in app** prompts are hidden automatically

The scroll counter measures downward movement in viewport heights. Scrolling back up does not add to the counter. Each service’s scroll allowance renews at its chosen interval, starting when that service’s budget is first opened. Browsing time resets at local midnight. Settings and usage are saved on the device.

## Code structure

- `SocialFocusActivity` wires the screen and lifecycle together for the release app.
- `SocialBrowser` configures the WebView, external-link handling, feed filters, and scroll bridge.
- `UsageManager` owns daily usage, limits, persistence, and foreground timing.
- `SettingsPanel` builds the settings UI, while `SocialPreferences` reads and writes saved site and filter options.
- `MenuIconDrawable` draws the menu icons.

## Build in Docker

This repository does not include an Android SDK or Gradle wrapper. The build runs in a Docker image
built from `docker/android-build.Dockerfile`, which provides JDK 25, Android SDK platform 35,
build tools 36.0.0, and Gradle 9.9.3 (Android Gradle Plugin 9.5.3).

Build a signed release:

```sh
./scripts/build-social-focus.sh
```

The script builds or refreshes the builder image, and Gradle downloads the dependencies it needs.
Set `ANDROID_BUILD_IMAGE` to override the default builder image name. Downloaded dependencies are
kept in the `social-focus-gradle-cache` volume and the signing key in `social-focus-android-home`.
Both volumes are created on the first build.

### Install the release on a phone

The build script verifies the release signature. Copy
`app/build/outputs/apk/release/short-visit.apk` to the phone and open it to install.
The minimum supported version is Android 6.0.

The script creates a dedicated release key on the first build. Back up the
`short-visit-release` directory in the `social-focus-android-home` volume securely.
For each GitHub release, increase `versionCode`, use a three-part `versionName` such as `0.8.4`,
and publish the signed `short-visit.apk` with the matching tag `v0.8.4`. Android requires the same
signing key for future updates. Older debug installations use the
same package name with a different key, so switching from debug to release requires
uninstalling the debug app, which erases its local data.

## Capture WebView test snapshots

In **Menu → Settings → Advanced settings**, turn on **Show Capture test snapshot in main menu**.
This app-wide setting is off by default. Return to browsing to use the action.

Open the X, Facebook, Instagram, or LinkedIn page you want to test, wait for the desired content to appear,
and select **Menu → Capture test snapshot**. On Android 6–9, grant storage permission when prompted.
Find the resulting `short-visit-*.json` file in **Downloads**.

Each file contains sanitized rendered HTML, the service hostname and normalized path, viewport,
scroll position, capture time, and WebView version when available. Captures replace post text and
omit page scripts, media URLs, form values, and browser storage. They retain structural attributes
such as site-provided test IDs. Use dedicated test accounts for captures you plan to share.

### Capture a URL from the emulator

With the persistent emulator running, build and install both APKs, open a page in Short Visit, and copy its snapshot to the local `snapshots/` directory:

```sh
./scripts/capture-social-focus.py --build 'https://www.instagram.com/' --selector 'article video'
```

Sign in inside Short Visit first for pages that require an account. The script preserves app data and uses the same snapshot writer as the menu action. It waits for the requested URL and optional CSS selector, then prints the absolute path of the new JSON. Use the site's final URL if it redirects to another path. Omit `--build` for repeated runs with the same APKs. Run `--help` for timeout, container, and output directory options.

The Codex skill for this workflow is in [skills/capture-short-visit-page](skills/capture-short-visit-page/SKILL.md).

## Run the Android regression tests

With an Android emulator or device connected to ADB, run:

```sh
gradle -PshortVisitSigningDir=/path/to/short-visit-release :app:connectedReleaseAndroidTest
```

The WebView tests replay saved pages from Facebook, X, Instagram, and LinkedIn with network loading disabled.
They cover video hiding, full-screen video scroll blocking, search and Explore filtering, and Instagram app prompts.
The suite also checks per-service settings and usage limits, including scroll allowance renewal and the local midnight reset.
The tests use isolated preferences and run without sign-ins.

To build and test both APKs with the Docker builder, run:

```sh
./scripts/build-social-focus.sh assembleReleaseAndroidTest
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

The emulator scripts default to `social-focus-emulator-android17`. Set `ANDROID17_CONTAINER_NAME` to choose another default, or pass a container name to reinstall, stop, restart, or rebuild. The reinstall preserves app data and daily usage.

To build and install the release APK on the Android 17 emulator, run:

```sh
./scripts/rebuild-social-focus.sh
```

The rebuild script replaces the `social-focus-emulator-android17` container and reuses its Android data volume. It installs the release APK, resets Short Visit’s daily usage, and prints the browser URL once the app launches. The default browser port is 6081. Set `ANDROID_BUILD_IMAGE` to override the default APK builder, `localhost/social-focus-android-builder:local`.

## Android 17 emulator in Docker

Build the release APK before starting the interactive Android 17 emulator.

```sh
./scripts/build-social-focus.sh
./scripts/start-android17-emulator.sh
```

The image is built from the already-pulled `ghcr.io/cirruslabs/android-sdk:36` base. Its Dockerfile installs the Android 17 API 37.0 Google Play system image and the VNC packages, then exposes noVNC on `http://localhost:6081`. The container receives `/dev/kvm` for CPU acceleration; rendering uses software graphics. The browser port is bound to localhost, and the script does not use `--privileged` or mount host files. It does not accept Android SDK licenses automatically; if Google requires a license that is not already present in the base image, the build will stop for manual handling.

The first build needs network access from Docker to fetch Ubuntu packages and Google SDK components and to accept the Android SDK licenses. Android data, including the emulator's app and account state, persists in the `social-focus-android17-data` volume.

To stop the emulator, run:

```sh
./scripts/stop-social-focus.sh
```

To restart the emulator and reset the app's daily usage, run:

```sh
./scripts/restart-social-focus.sh
```

Restart uses the image already attached to the container. After changing the emulator Dockerfile or entrypoint, run `./scripts/rebuild-social-focus.sh` once to apply those changes to your existing emulator.

To inspect the image contents before building, review `docker/android17-emulator.Dockerfile` and `docker/android17-emulator-entrypoint.sh`.

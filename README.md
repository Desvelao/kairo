# Kairo

Native Android app (Kotlin, Jetpack Compose, Material 3). Everything builds inside Docker; nothing but Docker
(and `make`) is needed on the host.

## Screenshots

<p>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/user_manual/images/dashboard-dark.png">
  <img src="docs/user_manual/images/dashboard-light.png" alt="Dashboard with a running timer, two goals with streaks, average sleep and mood, and a line chart of sleep per night" width="200">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/user_manual/images/dashboard-charts-dark.png">
  <img src="docs/user_manual/images/dashboard-charts-light.png" alt="More dashboard widgets: a donut of workouts by type, a heatmap of coffee by weekday and hour, and a goal ring" width="200">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/user_manual/images/record-dark.png">
  <img src="docs/user_manual/images/record-light.png" alt="Record sheet with one-tap event types above the list of all event types" width="200">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/user_manual/images/events-dark.png">
  <img src="docs/user_manual/images/events-light.png" alt="Events list with search, filters and the latest events" width="200">
</picture>
</p>

The data shown is invented.

## Download

Get the APK from the [latest release](https://github.com/Desvelao/kairo/releases/latest) (Android 8.0 or later). To
verify it, download `SHA256SUMS` to the same folder and run:

```bash
sha256sum --check --ignore-missing SHA256SUMS
```

## Commands

```bash
make image      # build the dev image (once, and after Dockerfile changes)
make check      # unit tests and lint
make dev        # debug APK in dist/<app>-<version>-<yyyymmddhhmm>.apk (versionName `<version>-YYYYMMDDHHmm`, versionCode `yyMMddHH`)
make install    # install on a device/emulator
make release    # signed APK and AAB (needs signing, see below)
make manual     # user manual in dist/user-manual.pdf
make screenshots # retake the screenshots (headless emulator in Docker, several GB on first use, needs /dev/kvm)
make help       # every target
```

Without `make`: `docker compose run --rm dev ./gradlew :core:test testDebugUnitTest lint`.
CI runs the same targets with `RUN=` (no Docker wrapper).

The user manual is in [`docs/user_manual/`](docs/user_manual/README.md).

## App parameters

The name, id and URL are build parameters. Precedence: `-P` Gradle property, then environment variable, then the
tracked `app.properties`, then the default in `app/build.gradle.kts`.

| Parameter | `app.properties` |
|---|---|
| `APP_NAME` | `Kairo` |
| `APP_ID` | `io.github.desvelao.kairo` |
| `APP_URL` | `https://github.com/Desvelao/kairo` |
| `APP_VERSION_NAME` / `APP_VERSION_CODE` | not set (the release workflow sets them; defaults `0.1.0` / `1`) |

```bash
APP_NAME="My App" APP_ID=com.example.myapp make dev
```

`make dev` and `make install` set their own version: `<version>-<stamp>`, where the version is `APP_VERSION_NAME` or
else the latest release in `CHANGELOG.md`. The version code comes from the stamp, so `APP_VERSION_CODE` is ignored.

## Release signing

Create a keystore inside the container (kept out of git) and `keystore.properties`:

```bash
docker compose run --rm dev bash -c '
  PW=$(head -c 24 /dev/urandom | base64 | tr -dc A-Za-z0-9 | head -c 24)
  keytool -genkeypair -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=Release" -storepass "$PW" -keypass "$PW"
  printf "storeFile=release.jks\nstorePassword=%s\nkeyAlias=release\nkeyPassword=%s\n" "$PW" "$PW" > keystore.properties'
```

Or pass `SIGNING_KEYSTORE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` as environment
variables. A release build without signing details fails on purpose. Back up the keystore: losing it means you
cannot update an installed app.

## Releases

`.github/workflows/release.yml` tests, signs and builds the app on GitHub and publishes a GitHub Release.

1. Add repository secrets: `SIGNING_KEYSTORE_BASE64` (`base64 -w0 release.jks`), `SIGNING_STORE_PASSWORD`,
   `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.
2. Move the `Unreleased` entries in `CHANGELOG.md` under a new `## [x.y.z] - date` heading.
3. Tag and push: `git tag v1.2.3 && git push origin v1.2.3`. Pre-release tags (`v1.2.3-rc.1`, `-beta.N`, `-alpha.N`)
   create a GitHub pre-release.

Release tags use `versionCode = major*10000 + minor*100 + patch` and `versionName` `1.2.3+<sha>`.

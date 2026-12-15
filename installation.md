# Build and install

## Intended baseline

- Flutter stable 3.50.3 with bundled Dart 3.14.3.
- Android SDK platform/target 36, minimum SDK 24.
- Flutter 3.50.3 Android template: Gradle 9.5.0, Android Gradle Plugin 9.3.1, Kotlin Gradle Plugin 2.4.20.
- JDK 17 minimum for this Flutter Android template; JDK 21 is present on the inspected machine and meets that minimum.

No third-party Dart packages are required for the initial native-channel prototype. The sensor, location, notification and SQLite APIs come from Android. Add dependencies only for a documented need and keep the runtime manifest free of `INTERNET`.

## Inspected Windows environment

- Flutter and Dart executables: not installed/on PATH.
- Android SDK: `C:\Users\a694039\AppData\Local\Android\Sdk`, platform 36, build-tools 36.1.0.
- ADB: available at `C:\Users\a694039\AppData\Local\Android\Sdk\platform-tools\adb.exe`, not on PATH.
- Android `sdkmanager`: not present.
- `java` on PATH: Temurin JDK 21. `JAVA_HOME`: existing JDK 11 path. Flutter 3.50.3's Android Gradle setup requires at least JDK 17, so use a project-local shell environment pointing to JDK 21 after verifying it with `flutter doctor`; do not change global machine settings without user approval.
- Flutter 3.50.3 Windows archive is 1.87 GB, so it was not installed automatically in the shared environment.

## After installing Flutter

From the repository root:

```powershell
flutter doctor -v
flutter pub get
flutter analyze
flutter test
flutter build apk --debug
flutter build apk --release
```

Without signing configuration, the release build uses Android's **debug signing key**. It is an optimized test build, not a production-signed release; do not distribute it as a production APK.

For a production-signed APK, use an existing, securely backed-up Android release keystore outside the repository. Set all four process environment variables `ROADTRACK_KEYSTORE_PATH` (absolute file path), `ROADTRACK_KEYSTORE_PASSWORD`, `ROADTRACK_KEY_ALIAS`, and `ROADTRACK_KEY_PASSWORD`, then run `flutter build apk --release`. Partial configuration and missing keystore files fail the build. Do not commit keys or passwords, print them in logs, or lose the signing key needed for future updates. Verify the resulting certificate with Android SDK `apksigner verify --print-certs` before distribution. The project does not create or manage a production key.

For a connected physical device, verify permissions, foreground notification, screen-off collection, GPS loss/recovery, monotonic timestamp ordering, persisted sample counters, interruption recovery and export checksums. Unit tests alone do not validate physical accuracy.

The GitHub workflow also runs `testDebugUnitTest`, which executes pure JVM math/calibration tests and does not launch an Android emulator. Debug and debug-signed release APKs have been built locally; neither has been validated on a physical device. See [validation.md](validation.md).

## GitHub Actions

`.github/workflows/android-apk.yml` runs on pushes to `main`, pull requests, and manual dispatch. It uses Flutter 3.50.3 and JDK 21, resolves packages, runs `flutter analyze` and `flutter test`, builds a **debug** APK, checks its merged manifest for the Internet permission, and uploads `roadtrack-debug-apk` for 14 days. This is a CI build artifact, not a release-signed APK and not an automated Play Store deployment. Release deployment must be configured separately with protected secrets and an agreed release policy.

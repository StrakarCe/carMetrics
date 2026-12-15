# ROADTRACK progress

## Completed

- Reviewed the product requirements and confirmed the requested full application scope.
- Selected Flutter for the UI and Kotlin as the sole owner of acquisition and local SQLite.
- Documented architecture, versioned data model, sensor behavior, calibration constraints, processing strategy and Windows toolchain findings.
- Verified official Flutter 3.50.3 stable metadata (Dart 3.14.3) and its Android Gradle defaults.
- Added the initial Flutter diagnostics/recording UI and versioned MethodChannel/EventChannel adapter.
- Added Kotlin sensor inventory, sampling-rate measurement, a location foreground service, GPS/IMU capture and batched SQLite persistence.
- Added a runtime manifest without the `INTERNET` permission and explicit recording permissions/notification.
- Added GitHub Actions to analyze and build a debug APK on pushes, pull requests, and manual dispatch, then upload it as an artifact.
- Added pure Kotlin coordinate, calibration, acceleration, filtering and longitudinal-event primitives with JVM unit tests.
- Ran pure JVM tests locally using the Kotlin compiler and JUnit bundled with IntelliJ; no Android emulator was used.
- Compiled native Kotlin against the installed Android 36 API using temporary Flutter channel stubs; this does not replace a real Flutter/Gradle build.
- Added schema version 2 to preserve complete raw sensor vectors as little-endian floats; version 1 rows retain only their originally stored components.
- Serialized ingestion shutdown with sensor callbacks so that the writer cannot finish before an in-flight sample has been queued; reject overlapping starts and mark stale trips interrupted before starting a new one.
- Fixed the previous GitHub Actions analyzer failure with a narrowly scoped Flutter Material import deprecation suppression, pending migration to the replacement library.

## In progress

- Static review and validation of the initial prototype; compilation/runtime behavior remain unverified.
- Integrating the standalone calibration and calculation primitives with vehicle profiles, recording and persistence.

## Remaining

- Runtime verification of sensor inventory, real observed-frequency diagnostics, and callback registration state.
- Runtime verification of the foreground service, durable trip capture, batched writes and interruption recovery.
- Persisted vehicle/mount profiles and calibration integration.
- GNSS-derived trip statistics, synchronized analysis, and motorcycle lean/confidence estimation.
- Flutter trip, history and analysis screens.
- CSV/JSON/GPX/native archive exports.
- Automated and physical-device validation.

## Known blockers and limitations

- Flutter/Dart are not installed. The official Flutter 3.50.3 Windows archive is 1.87 GB; it was not downloaded to this shared machine.
- Previous GitHub Actions run failed on a deprecated Material import before reaching the Android build; the targeted suppression still requires CI verification. No APK has been produced.
- Flutter/Dart analysis, Android build, on-device acquisition and end-to-end testing remain unverified locally.
- Motion thresholds and physical sensor accuracy have not been validated on an Android device.

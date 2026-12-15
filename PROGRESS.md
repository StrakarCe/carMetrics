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
- Added a CI check that fails if the merged debug manifest requests Internet access.
- GitHub Actions built and uploaded a debug APK for commit `31d9bb4`; the app has not been validated on a physical device.
- Added pure Kotlin coordinate, calibration, acceleration, filtering and longitudinal-event primitives with JVM unit tests.
- Ran pure JVM tests locally using the Kotlin compiler and JUnit bundled with IntelliJ; no Android emulator was used.
- Compiled native Kotlin against the installed Android 36 API using temporary Flutter channel stubs; this does not replace a real Flutter/Gradle build.
- Added schema version 2 to preserve complete raw sensor vectors as little-endian floats; version 1 rows retain only their originally stored components.
- Serialized ingestion shutdown with sensor callbacks so that the writer cannot finish before an in-flight sample has been queued; reject overlapping starts and mark stale trips interrupted before starting a new one.
- Added a paginated local trip history showing stored state, duration when available, sample counters and errors.
- Added live provider GPS speed to the recording dashboard with monotonic freshness and accuracy checks.
- Added monotonic live duration while the recording start is known to the running process.
- Added device-reported battery percentage to the dashboard, with an explicit unavailable state.
- Added free-space diagnostics and a provisional low-storage warning in the dashboard and recording notification.
- Added history search over saved vehicle-name snapshots and trip identifiers before pagination.
- Added confirmed deletion of non-recording trips and their stored raw GPS/IMU data, with native active-trip protection.
- Built a debug APK locally with history, GNSS summary, vehicle profiles, GPX and CSV export; Flutter analysis, widget tests and JVM tests passed without an emulator.
- Built an optimized release-variant APK locally, signed with the Android debug key only; it is not a production-signed release.
- Added optional release signing via four process environment variables; production key management remains external.
- Added an on-demand GNSS summary with estimated distance, provider speed and explicit quality/gap counters; provisional limits are documented in `algorithms.md`.
- Added estimated mean speed over valid GPS coverage and conservative stopped-time classification with explicit speed coverage.
- Added provisional GPS ascent/descent with vertical-accuracy checks, gap/spike rejection and altitude coverage.
- Added local vehicle profile creation, editing, deletion and trip selection, with a forward SQLite migration and historical name/type snapshots.
- Added vehicle-specific mount profiles, explicit orientation quaternions, trip selection and historical orientation snapshots with SQLite migration v4.
- Added explicitly described screen-up and upright mount orientation presets alongside custom quaternions.
- Added a bounded foreground stationary calibration, stability rejection, persistence and orientation revision tracking with SQLite migration v5.
- Added a pre-recording warning when vehicle, mount or current calibration is missing, while preserving explicitly acknowledged raw-only recording.
- Added sensor identity traceability for new calibrations with SQLite migration v6; identities for pre-v6 calibrations remain unknown.
- Added an on-demand motion summary using the saved mount orientation and bounded accelerometer/gravity pairing, with estimated peaks, provisional event counts and rejected-sample reporting.
- Added the gravity-corrected absolute vertical G peak to the motion summary.
- Added a paginated synchronized raw GPS/IMU timeline with a stable timestamp/source/id cursor and per-page scatter charts without interpolation.
- Added a shared per-page chart time cursor with nearest GPS and selected accelerometer samples bounded to one second.
- Added a paginated offline scatter trace of GPS positions without map tiles or invented connections.
- Added an experimental motorcycle roll summary using identified calibration sensors and gyro bias, with gap rejection and a capped heuristic stability indicator; it is not physically validated.
- Added streaming GPX export through Android's document picker, including gap segmentation and skipped-point reporting.
- Added streaming CSV export of stored trip, sensor, raw vector and GPS fields, including explicit nulls and exact vector bytes.
- Added streaming JSON export and ZIP archives with JSON, GPX, a manifest and SHA-256 integrity hashes.
- Fixed the previous GitHub Actions analyzer failure with a narrowly scoped Flutter Material import deprecation suppression, pending migration to the replacement library.

## In progress

- Static review and validation of the initial prototype; physical-device runtime behavior remains unverified.
- Integrating the standalone calculation primitives with recorded data and persisted calibration.

## Remaining

- Runtime verification of sensor inventory, real observed-frequency diagnostics, and callback registration state.
- Runtime verification of the foreground service, durable trip capture, batched writes and interruption recovery.
- Apply calibration in other versioned calculated streams.
- Additional GNSS statistics, longer-window analysis and physical validation of motorcycle lean estimation.
- Flutter live-trip details, summaries and analysis screens.
- Automated and physical-device validation.
- Production signing key provisioning and a release distribution policy.

## Known blockers and limitations

- Flutter/Dart were not preinstalled; Flutter analysis and history widget tests passed with an isolated session SDK.
- The APK built in CI is a debug artifact, not a release-signed APK; on-device acquisition and end-to-end behavior remain unverified.
- Motion thresholds and physical sensor accuracy have not been validated on an Android device.

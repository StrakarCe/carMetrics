# ROADTRACK

Offline Android vehicle telemetry app. Flutter provides the UI; Kotlin owns sensor/GPS acquisition, foreground recording and SQLite.

See [architecture.md](architecture.md), [database.md](database.md), [sensors.md](sensors.md), [calibration.md](calibration.md), [algorithms.md](algorithms.md), [installation.md](installation.md), and [PROGRESS.md](PROGRESS.md).

The prototype includes vehicle profiles, sensor inventory, measured callback rates, foreground trip recording, GPS/IMU samples, batched local SQLite writes, paginated trip history and an estimated GNSS summary with quality counters. GitHub Actions has produced a debug APK; acquisition and physical accuracy have not yet been validated on a device.

To export a finished trip's GPS track, open its history entry and select **Export GPX**, then choose a local destination in Android's document picker. The export reports invalid points skipped and splits tracks at gaps; it does not contain IMU data.

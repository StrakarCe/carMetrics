# ROADTRACK

Offline Android vehicle telemetry app. Flutter provides the UI; Kotlin owns sensor/GPS acquisition, foreground recording and SQLite.

See [architecture.md](architecture.md), [database.md](database.md), [sensors.md](sensors.md), [calibration.md](calibration.md), [algorithms.md](algorithms.md), [installation.md](installation.md), and [PROGRESS.md](PROGRESS.md).

The prototype includes vehicle profiles, sensor inventory, measured callback rates, foreground trip recording, GPS/IMU samples, batched local SQLite writes, paginated trip history and an estimated GNSS summary with quality counters. GitHub Actions has produced a debug APK; acquisition and physical accuracy have not yet been validated on a device.

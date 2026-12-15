# ROADTRACK

Offline Android vehicle telemetry app. Flutter provides the UI; Kotlin owns sensor/GPS acquisition, foreground recording and SQLite.

See [architecture.md](architecture.md), [database.md](database.md), [sensors.md](sensors.md), [calibration.md](calibration.md), [algorithms.md](algorithms.md), [installation.md](installation.md), and [PROGRESS.md](PROGRESS.md).

The first Flutter/Kotlin prototype source is in place: sensor inventory, measured callback rates, foreground trip recording, GPS/IMU samples and batched local SQLite writes. It has not been built or tested because Flutter is not installed on the inspected machine.

# ROADTRACK

Offline Android vehicle telemetry app. Flutter provides the UI; Kotlin owns sensor/GPS acquisition, foreground recording and SQLite.

See [architecture.md](architecture.md), [database.md](database.md), [sensors.md](sensors.md), [calibration.md](calibration.md), [algorithms.md](algorithms.md), [installation.md](installation.md), [validation.md](validation.md), and [PROGRESS.md](PROGRESS.md).

The prototype includes vehicle profiles, sensor inventory, measured callback rates, foreground trip recording, GPS/IMU samples, batched local SQLite writes, paginated trip history and an estimated GNSS summary with quality counters. GitHub Actions has produced a debug APK; acquisition and physical accuracy have not yet been validated on a device.

Mount profiles are associated with a vehicle and accept an explicitly supplied phone-to-vehicle quaternion (`w, x, y, z`), normalized on save. Select the vehicle and then its mount before recording. With the vehicle parked and the phone secured, a five-second stationary calibration can be run from the mount screen. Accepted results are stored and linked to subsequent trips until the mount orientation changes. Rotation and calibration details are included in structured exports; thresholds and accuracy remain unvalidated on a physical device.
The mount editor offers exact screen-up presets for each cardinal top direction and a vertical, screen-rearward/top-up preset. Use one only if it matches the physical mounting; other orientations require a custom quaternion.

Starting without a vehicle, mount or current mount calibration requires acknowledging a warning. Raw recording remains possible, but vehicle-frame or calibrated analysis may be unavailable.
While recording, the dashboard displays provider GPS speed only for a recent fix with usable horizontal accuracy; an absent or stale speed is shown as unavailable rather than zero. It is an estimate, not a certified speedometer.
The live duration uses the monotonic start time while it is known in the running process; after a process restart it may be unavailable. Completed-trip duration remains available from stored timestamps when valid.
The dashboard also reports the battery percentage when Android provides it, refreshed during recording or when diagnostics are refreshed.
Available app-storage space is checked at the same times. Below 256 MiB the dashboard and recording notification warn of possible failure; this threshold is provisional and cannot guarantee enough space for a trip.

The motion analysis accessible from a finished trip summarizes gravity-corrected acceleration using the recorded mount orientation. It displays the selected sensor keys, rejected-sample count and provisional event counts. It does not apply calibration bias or filtering; missing orientation or sensor data is reported rather than replaced with zero. These estimates are not certified.

The GNSS summary includes estimated mean speed over valid GPS intervals, estimated stopped time where both endpoint speeds and their reported accuracies allow classification, and estimated ascent/descent from altitude with usable vertical accuracy. It shows coverage separately; missing, ambiguous, transition and gap intervals are excluded, so these are not full-trip guarantees.

Finished or interrupted trips can be permanently deleted from history after confirmation. This removes their stored raw GPS and sensor samples as well; previously exported files remain untouched. Active recordings cannot be deleted.
History can also be searched by the recorded vehicle name or trip ID; the search is applied before pagination, including for historical vehicle snapshots.

The motion screen also opens a paginated synchronized timeline of raw GPS, accelerometer, gyroscope and gravity records, ordered on the shared monotonic clock. Each page can display scatter charts of GPS speed and a selected accelerometer's phone-frame X component on the same time interval. A shared cursor reports the nearest GPS and selected accelerometer samples within one second on that page; the samples may not be simultaneous. No points are interpolated or connected across gaps; charts use separate vertical scales and raw, uncalibrated values. Sensor rows show their first three components; complete vectors remain available in structured exports. Missing values are displayed as unavailable.
The GNSS summary also opens a paginated offline GPS trace. It plots raw valid-coordinate positions without connecting them, map tiles or a distance scale; each page is scaled independently and GPS position errors remain visible. This is not a map.

For a finished motorcycle trip, the motion screen also offers an **Experimental lean estimate**. It needs a saved mount orientation and calibration identifying the recorded accelerometer, gravity sensor and gyroscope; only then is the gyro bias applied. Short or unstable data produces no angle. Its capped stability score is a heuristic, not a probability or accuracy guarantee. Acceleration in turns can distort the estimate; it is not physically validated and must not be used for riding or safety decisions.

To export a finished trip's GPS track, open its history entry and select **Export GPX**, then choose a local destination in Android's document picker. The export reports invalid points skipped and splits tracks at gaps; it does not contain IMU data.

**Export CSV** saves trip metadata, sensor descriptions, raw sensor measurements and GPS measurements. Rows are grouped by record type; within each measurement type they are ordered by monotonic time. Missing values are `\N`. Text fields are JSON string literals inside CSV cells, preserving special characters and preventing spreadsheet formula interpretation; decode them as JSON to recover the original text. `values_le_hex` is the exact little-endian float vector; it is missing for older recordings whose full vector was not stored.

The same export menu offers **JSON** and **ZIP**. JSON is a streaming `roadtrack-json-v1` object with a `records` array containing the same grouped records as CSV. Integer fields are decimal strings to preserve 64-bit precision, finite decimal fields are JSON numbers, non-finite decimal values are strings, and missing values are `null`; fields not applicable to a record are omitted. `values_le_hex` preserves the raw vector bytes.

The ZIP archive contains `trip.json`, `track.gpx`, and `manifest.json`. The `roadtrack-archive-v1` manifest stores SHA-256 digests of the uncompressed JSON and GPX bytes in `sha256`, plus decimal-string counts `writtenRows`, `writtenPoints`, and `skippedPoints`. A failed export can leave an incomplete file at the chosen destination; discard it and retry.

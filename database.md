# Local database

Kotlin owns one SQLite database in the app-private files directory. The Android service is its only writer. All inserts happen on a dedicated writer thread in transactions; UI queries are paginated and run off the main thread.

The current prototype implementation is schema version 6 and contains `vehicles`, `mount_profiles`, `calibrations`, `trips`, `sensors`, `raw_measurements`, and `gps_measurements`. `raw_measurements.values_blob` stores every source component as ordered little-endian IEEE 754 32-bit floats. The first five values are also kept in the original columns for compatibility. Rows recorded before version 2 have a null blob: their original values beyond the first five cannot be recovered. Version 3 adds vehicle profiles and nullable vehicle references plus name/type snapshots on trips; older trips remain unassigned. Version 4 adds mount profiles and nullable mount references plus name/quaternion snapshots on trips. Version 5 adds stationary calibration records, mount orientation revisions and optional trip calibration references; existing trips retain null references. Version 6 records the exact accelerometer, gravity and gyroscope keys used in each calibration; pre-v6 records have unknown sensor identities. The fuller logical model below is planned, not yet present in the prototype; adding it requires a forward migration and existing data must be retained.

Up to 100 vehicle profiles can be stored. Editing a profile does not change the name or type saved with previous trips. A profile used by a recording cannot be deleted; deleting an unused profile clears its foreign key from past trips while retaining their snapshots.

Up to 100 mount profiles can be stored. Each belongs to a vehicle and stores a normalized phone-to-vehicle quaternion. A selected mount must belong to the selected vehicle. The trip snapshots its mount name and orientation, so later edits or deletion do not change historical orientation; editing or deleting a mount used by a recording is rejected. Deleting a vehicle also deletes its mounts and clears their references from past trips while preserving snapshots.

An accepted calibration stores its algorithm version, sensor keys, sample count, duration, means, deviations and stability quality. A trip references the latest calibration for the selected mount's current orientation revision, if one exists. Changing the orientation increments the revision and requires recalibration, including if the previous orientation is later restored. Deleting a mount detaches its calibrations but retains them for historical trips; structured exports include the associated calibration values. Unknown pre-v6 sensor identities cannot establish that a bias matches a recorded sensor.

Explicitly deleting a non-recording trip removes its raw sensor and GPS rows through SQLite foreign-key cascades in the same transaction. Vehicle profiles, mount profiles, calibrations and files exported previously are retained; active trips are rejected.

## Planned full schema

The schema below defines the durable contract; implement migrations with monotonically increasing `user_version`. Do not delete raw data when recalculating derived data.

```sql
CREATE TABLE vehicles (
  id TEXT PRIMARY KEY NOT NULL,
  name TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('car', 'motorcycle')),
  created_utc_ms INTEGER NOT NULL
);

CREATE TABLE mount_profiles (
  id TEXT PRIMARY KEY NOT NULL,
  vehicle_id TEXT REFERENCES vehicles(id) ON DELETE SET NULL,
  name TEXT NOT NULL,
  mount_kind TEXT NOT NULL,
  phone_to_vehicle_quaternion TEXT,
  created_utc_ms INTEGER NOT NULL
);

CREATE TABLE calibrations (
  id TEXT PRIMARY KEY NOT NULL,
  mount_profile_id TEXT REFERENCES mount_profiles(id) ON DELETE SET NULL,
  created_utc_ms INTEGER NOT NULL,
  accel_bias_x REAL, accel_bias_y REAL, accel_bias_z REAL,
  gyro_bias_x REAL, gyro_bias_y REAL, gyro_bias_z REAL,
  gravity_x REAL, gravity_y REAL, gravity_z REAL,
  quality REAL NOT NULL,
  details_json TEXT NOT NULL
);

CREATE TABLE sensors (
  sensor_key TEXT PRIMARY KEY NOT NULL,
  android_type INTEGER NOT NULL,
  name TEXT NOT NULL,
  vendor TEXT NOT NULL,
  version INTEGER NOT NULL,
  resolution REAL NOT NULL,
  max_range REAL NOT NULL,
  power_ma REAL NOT NULL,
  min_delay_us INTEGER NOT NULL,
  max_delay_us INTEGER NOT NULL,
  reporting_mode INTEGER NOT NULL,
  is_wake_up INTEGER NOT NULL,
  is_dynamic INTEGER NOT NULL,
  is_additional_info INTEGER NOT NULL,
  is_physical_classification TEXT NOT NULL
);

CREATE TABLE trips (
  id TEXT PRIMARY KEY NOT NULL,
  vehicle_id TEXT REFERENCES vehicles(id) ON DELETE SET NULL,
  mount_profile_id TEXT REFERENCES mount_profiles(id) ON DELETE SET NULL,
  calibration_id TEXT REFERENCES calibrations(id) ON DELETE SET NULL,
  state TEXT NOT NULL CHECK (state IN ('recording', 'completed', 'interrupted', 'error')),
  started_utc_ms INTEGER NOT NULL,
  started_elapsed_ns INTEGER NOT NULL,
  ended_utc_ms INTEGER,
  ended_elapsed_ns INTEGER,
  metadata_json TEXT NOT NULL DEFAULT '{}'
);

CREATE TABLE raw_measurements (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  trip_id TEXT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
  sensor_key TEXT NOT NULL REFERENCES sensors(sensor_key),
  elapsed_ns INTEGER NOT NULL,
  utc_ms INTEGER NOT NULL,
  accuracy INTEGER,
  value_0 REAL NOT NULL,
  value_1 REAL,
  value_2 REAL,
  value_3 REAL,
  value_4 REAL,
  values_blob BLOB
);
CREATE INDEX raw_measurements_trip_time
  ON raw_measurements(trip_id, elapsed_ns, id);

CREATE TABLE gps_measurements (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  trip_id TEXT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
  elapsed_ns INTEGER NOT NULL,
  utc_ms INTEGER NOT NULL,
  latitude REAL NOT NULL,
  longitude REAL NOT NULL,
  altitude_m REAL,
  speed_mps REAL,
  bearing_deg REAL,
  horizontal_accuracy_m REAL,
  vertical_accuracy_m REAL,
  speed_accuracy_mps REAL,
  bearing_accuracy_deg REAL,
  satellites_used INTEGER,
  provider TEXT NOT NULL
);
CREATE INDEX gps_measurements_trip_time
  ON gps_measurements(trip_id, elapsed_ns, id);

CREATE TABLE processed_measurements (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  trip_id TEXT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
  elapsed_ns INTEGER NOT NULL,
  utc_ms INTEGER NOT NULL,
  stream TEXT NOT NULL,
  value_0 REAL, value_1 REAL, value_2 REAL, value_3 REAL,
  confidence REAL,
  algorithm_version TEXT NOT NULL
);
CREATE INDEX processed_measurements_trip_stream_time
  ON processed_measurements(trip_id, stream, elapsed_ns, id);

CREATE TABLE trip_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  trip_id TEXT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
  elapsed_ns INTEGER NOT NULL,
  utc_ms INTEGER NOT NULL,
  kind TEXT NOT NULL,
  severity REAL,
  details_json TEXT NOT NULL
);
CREATE INDEX trip_events_trip_time ON trip_events(trip_id, elapsed_ns);

CREATE TABLE trip_statistics (
  trip_id TEXT PRIMARY KEY NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
  distance_m REAL,
  duration_ms INTEGER,
  stopped_ms INTEGER,
  max_speed_mps REAL,
  mean_speed_mps REAL,
  metrics_json TEXT NOT NULL DEFAULT '{}',
  quality_json TEXT NOT NULL DEFAULT '{}'
);
```

`sensor_key` identifies a concrete Android sensor, not just its type, so duplicate physical/virtual implementations can be diagnosed. Samples store a reference plus the exact source vector; derived streams carry an algorithm version for reproducibility.

## Write and recovery rules

- Use foreign keys and explicit transactions for batches; use WAL where supported and appropriate.
- Persist a trip row with `recording` before registering acquisition callbacks.
- Update to `completed` only after stopping callbacks and flushing all queued rows successfully.
- On next launch, any stale `recording` row is surfaced as interrupted/recoverable; never silently mark it complete.
- Persist loss/error counters and expose queue overflow or disk-space failures to the UI/notification.
- Use parameterized statements and explicit schema migrations; do not perform one transaction per sensor callback.

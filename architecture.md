# ROADTRACK architecture

## Scope and trust boundaries

ROADTRACK is an Android-only, offline-first application. Flutter owns presentation and user commands; a native Kotlin foreground service owns sensor and location acquisition, time correlation, the single SQLite writer, and recovery of active trips. No account, backend, analytics, map-tile download, or network permission is required for recording.

The app must be started by the visible activity. Once running, its location foreground service continues independently from Flutter UI lifecycle, including while the screen is off. Android or a manufacturer can still stop the process; active-trip recovery must disclose this limitation rather than claim uninterrupted service.

## Component layout

```text
Flutter UI
  ├─ setup, vehicle/mount profiles, calibration
  ├─ trip dashboard, history, charts, export selection
  └─ MethodChannel commands + low-rate EventChannel state
             │
             ▼
Android Kotlin
  ├─ MainActivity: permission flow and channel adapter
  ├─ Foreground trip service: SensorManager + LocationManager
  ├─ single bounded ingestion queue and batched writer
  ├─ versioned SQLite repository/migrations
  └─ calibration/processing/export services
```

High-rate samples never cross a platform channel. Kotlin persists raw samples first and emits only low-rate trip status/counters; Flutter reads bounded, paginated results for history/analysis. SQLite is owned exclusively by Kotlin to avoid concurrent writers.

## Communication contract

Channels are versioned and namespaced `roadtrack/control/v1` and `roadtrack/events/v1`.

Initial methods:

| Method | Input | Result |
|---|---|---|
| `getCapabilities` | none | sensors and static characteristics; no claim that a requested rate was achieved |
| `getTripState` | none | idle, recording, interrupted, or error plus persisted trip id |
| `getTripHistory` | optional previous start timestamp and trip id, optional vehicle-name/trip-id search | up to 30 matching stored trips, ordered newest first, and a `hasMore` flag |
| `deleteTrip` | non-recording trip id | delete the trip and its recorded measurements after user confirmation; active or missing trips return errors |
| `getGnssSummary` | trip id | estimated distance, provider maximum speed and GNSS quality counters computed from stored fixes |
| `getMotionSummary` | finished trip id | on-demand gravity-corrected vehicle-frame peaks, provisional event counts and sample quality counters, or an explicit unavailable reason |
| `getTripTimeline` | finished trip id and optional `(elapsedNs, source, id)` cursor | up to 50 raw GPS and IMU records ordered on a shared monotonic timeline |
| `getTripGpsTrack` | finished trip id and optional GPS `(elapsedNs, source, id)` cursor | up to 100 raw GPS records for the paginated offline trace |
| `exportGpx` | non-recording trip id | Android document picker followed by exported/skipped point counts, cancellation, or explicit error |
| `exportCsv` | non-recording trip id | Android document picker followed by exported row count, cancellation, or explicit error |
| `exportJson`, `exportArchive` | non-recording trip id | Android document picker followed by export counts, cancellation, or explicit error |
| `startTrip` | optional vehicle id and mount id | started trip id or explicit permission/storage/service error; a mount must belong to the chosen vehicle |
| `listVehicles`, `saveVehicle`, `deleteVehicle` | vehicle details or id | local vehicle profiles or explicit validation/storage error |
| `listMounts`, `saveMount`, `deleteMount` | vehicle id, mount details or id | vehicle-specific mount profiles or explicit validation/storage error |
| `calibrateMount` | mount id | five-second stationary sensor calibration, accepted/rejected result or explicit sensor/storage error |
| `stopTrip` | trip id | final counters and completion state |
| `getTripSummary` | trip id | stored summary |
| `getMeasurements` | trip id, stream, cursor, limit | bounded ordered page |

Events include `tripState`, `samplingRates`, `recordingCounters`, `gpsState`, and `storageWarning`. Event messages are snapshots, not the durable source of truth; clients reconnect using `getTripState`. The contract includes a schema/API version and unknown fields must be safely ignored.

The current history implementation uses `getTripHistory` with a `(startedUtcMs, id)` cursor. The displayed duration is derived from monotonic start/end times when both are available; an interrupted trip without an end time has no inferred duration. Existing history counters are the last persisted counters, not live samples.

GPX export streams saved GPS positions without loading the complete track into memory. Invalid coordinates are counted and skipped; timestamp reversals, invalid positions and gaps over 15 seconds split track segments. GPX contains no IMU samples. Active trips cannot be exported.

CSV export streams a trip row followed by referenced sensor metadata, raw sensor and GPS rows. Nulls use `\N`, text columns contain JSON string literals, and `values_le_hex` preserves the exact stored raw vector. A null vector on pre-v2 rows does not imply the original vector was empty. These exports do not include calculated or calibrated streams.

## Time and data integrity

Each IMU sample stores the source `SensorEvent.timestamp` (monotonic ns), a UTC estimate derived from a monotonic-to-wall-clock anchor, sensor type, accuracy, and unmodified values. A wall-clock adjustment never changes the monotonic timeline. GPS records retain Android elapsed-realtime time and all available accuracy fields; missing fields remain SQL `NULL`.

Raw, normalized, filtered, and calculated data are separate streams. Writes are batched on one writer thread. The queue is bounded; overflow, SQLite errors, rejected samples, and storage warnings increment visible diagnostics and must never be reported as a successful complete recording.

## Offline and safety requirements

- Runtime manifest declares no `INTERNET` permission.
- Sensor and GPS acquisition work without maps or network.
- Do not interact with the phone while driving; the dashboard is informational and recording controls are intended for stationary use.
- Lean angle and derived events are estimates, not certified measurements. Every estimate carries quality/confidence metadata.
- A stopped process, force-stop, shutdown, permission revocation, full storage, and device-specific background policies are explicit failure/recovery cases.

## Toolchain baseline

Verified against the official Flutter 3.50.3 stable release metadata: bundled Dart 3.14.3. That Flutter release's Android template declares Gradle 9.5.0, Android Gradle Plugin 9.3.1, Kotlin Gradle Plugin 2.4.20, compile/target SDK 36, and minimum SDK 24. Java 17 is the documented minimum for that template; the detected JDK 21 meets it. Prefer the Flutter-generated Gradle wrapper/template rather than maintaining a second manually assembled toolchain.

The machine has Android SDK platform 36, build-tools 36.1.0, and ADB installed (ADB is not on PATH). Flutter/Dart and Android SDK command-line tools are absent, so this repository cannot currently be generated/analyzed/built here. See [installation.md](installation.md).

# Sensor acquisition

## Requested rates

| Stream | Requested rate | Period |
|---|---:|---:|
| Accelerometer | 100 Hz | 10,000 µs |
| Gyroscope | 100 Hz | 10,000 µs |
| Gravity | 50 Hz | 20,000 µs |
| Rotation vector | 50 Hz | 20,000 µs |
| Magnetic field | 25 Hz | 40,000 µs |
| GNSS | 1 Hz initially | 1,000 ms |
| Pressure and other available sensors | 1 Hz initially | 1,000 ms |

These are requests, never measured results. Record each sensor's `minDelay`, `maxDelay`, reporting mode, and actual callback rate over rolling windows. Android may coalesce, throttle, or decline events. The initial rates are all below the Android 12 high-rate threshold; if user-configurable rates are added, validate permissions and platform limits instead of assuming high-rate access.

## Inventory

Enumerate `SensorManager.getSensorList(Sensor.TYPE_ALL)` and persist name, vendor, version, resolution, maximum range, power, delay bounds, reporting mode and wake-up/dynamic flags. Group by Android type while retaining separate sensor identity. Android does not expose a universal reliable physical-vs-virtual flag for all sensors; classify using known type/reporting/source metadata and disclose uncertain classification rather than claiming independence.

## Callback and timestamp rules

Use the event timestamp in monotonic nanoseconds as the sample timestamp. Copy `SensorEvent.values` before returning from the callback. Do not retain `SensorEvent` objects. Calculate observed frequency from timestamp deltas, with jitter and sample count; reset the estimator after a gap. `accuracy` and availability can be unknown.

Acquisition continues if GNSS is temporarily unavailable; write no synthetic location rows and emit a gap/quality status. For location fixes, preserve elapsed-realtime and all provider accuracy fields.

## Android behavior

Run acquisition from a user-started foreground service, registered with the location foreground-service type and required runtime permissions. Keep the notification visible. Sensor request periods and GPS intervals are hints subject to OS/device limits. Test screen-off, permission denial/revocation, process recreation and multiple OEM power policies on actual devices.

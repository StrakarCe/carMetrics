# Processing and metrics

Processing is independent from Flutter and versioned so historical raw data can be recalculated. All algorithms consume monotonic time and preserve missing intervals.

## Units and axes

- Android accelerometer and linear acceleration: m/s².
- Gyroscope: rad/s.
- GNSS speed: m/s.
- Gravity conversion: 1 g = 9.80665 m/s².
- Vehicle frame: X forward, Y left, Z up.

Keep raw acceleration, gravity-corrected acceleration, filtered acceleration and calculated metrics in distinct streams. Record algorithm version and confidence/quality with estimates.

## Initial algorithms

- Coordinate conversion: quaternion rotation with normalized quaternion and tests for identity and 90° axis rotations.
- Stationary calibration: bounded sample window, monotonic timestamp checks, acceleration/gyro stability checks, plausible gravity and rotation checks, and gyro-bias estimate; thresholds are configurable provisional defaults. The pure engine is not yet connected to the recording UI or persistence.
- Linear acceleration: subtract Android's gravity stream from the raw accelerometer without overwriting either source; transform both into the vehicle frame before calculating G-force.
- Distance: integrate only consecutive valid GNSS fixes; reject/flag fixes whose accuracy is unavailable or outside configured bounds; preserve gaps and avoid invented positions.
- Speed: retain provider speed and accuracy; derive a secondary GPS speed only for sufficiently spaced valid fixes and label it as derived.
- Filtering: deterministic low-pass or complementary filters with explicit sample delta and reset on large time gaps.
- Events: the current standalone longitudinal detector provides hysteresis, minimum duration, gap detection and peak tracking. Cooldown, position, speed context, quality, persistence and UI integration remain to be implemented.
- Lean: fuse gyroscope integration with gravity/rotation-vector correction; dynamic acceleration degrades confidence. Motorcycle lean is an estimate and must not be presented as certified.

Thresholds and estimator parameters require simulation fixtures and physical validation before user-facing performance claims.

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
- Stationary calibration: five-second foreground sample window, bounded timestamp pairing, acceleration/gyro stability checks, plausible gravity and rotation checks, and gyro-bias estimate; thresholds are provisional. Accepted results are persisted and associated with later trips, but are not yet applied to measurements.
- Linear acceleration: subtract Android's gravity stream from the raw accelerometer without overwriting either source; transform both into the vehicle frame before calculating G-force.
- Motion summary: for each sensor type, select the recorded sensor key with the most samples (ties by key), then stream accelerometer and gravity rows in timestamp/id order. Use only reliable, finite three-axis vectors; pair acceleration with the latest preceding gravity sample at most 100 ms old. Rotate their difference using the trip's saved mount quaternion. Report raw peak positive/negative longitudinal, absolute lateral and total linear G, valid/rejected samples, and provisional longitudinal event counts. Rejected samples and long gaps split events. No calibration bias or smoothing is applied; changing sensor selection is not yet supported.
- GNSS summary: process stored fixes in monotonic order. A fix needs valid coordinates and horizontal accuracy above 0 and at most 50 m. Break intervals at rejected fixes, timestamp discontinuities, gaps over 15 s, or position jumps implying more than 100 m/s. Sum straight-line displacements only after they exceed the combined reported accuracy of the anchor and current fix. This provisional estimate can under- or overestimate actual distance, especially on curves or with drifting positions.
- Speed: show the maximum non-negative provider speed up to 100 m/s from valid fixes; missing or out-of-range speeds are not substituted. No provider-speed accuracy correction or derived speed is currently included.
- GNSS summaries report valid/rejected fix counts, gaps, and time covered by valid intervals. Distance remains unavailable until at least one valid interval exists; gaps are never interpolated.
- Filtering: deterministic low-pass or complementary filters with explicit sample delta and reset on large time gaps.
- Events: the motion summary uses the longitudinal detector's provisional 0.25 g start and 0.15 g stop thresholds, 0.3 s minimum duration and 0.5 s maximum gap. Cooldown, position, speed context, quality and persistence remain to be implemented.
- Lean: fuse gyroscope integration with gravity/rotation-vector correction; dynamic acceleration degrades confidence. Motorcycle lean is an estimate and must not be presented as certified.

Thresholds and estimator parameters require simulation fixtures and physical validation before user-facing performance claims.

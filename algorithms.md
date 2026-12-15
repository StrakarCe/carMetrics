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
- Stationary calibration: five-second foreground sample window, bounded timestamp pairing, acceleration/gyro stability checks, plausible gravity and rotation checks, and gyro-bias estimate; thresholds are provisional. Accepted results are persisted and associated with later trips. The lean estimate applies gyro bias only for matching identified sensors; other calculated streams do not yet apply calibration.
- Linear acceleration: subtract Android's gravity stream from the raw accelerometer without overwriting either source; transform both into the vehicle frame before calculating G-force.
- Motion summary: for each sensor type, select the recorded sensor key with the most samples (ties by key), then stream accelerometer and gravity rows in timestamp/id order. Use only reliable, finite three-axis vectors; pair acceleration with the latest preceding gravity sample at most 100 ms old. Rotate their difference using the trip's saved mount quaternion. Report raw peak positive/negative longitudinal, absolute lateral and vertical, and total linear G, valid/rejected samples, and provisional longitudinal event counts. Rejected samples and long gaps split events. No calibration bias or smoothing is applied; changing sensor selection is not yet supported.
- GNSS summary: process stored fixes in monotonic order. A fix needs valid coordinates and horizontal accuracy above 0 and at most 50 m. Break intervals at rejected fixes, timestamp discontinuities, gaps over 15 s, or position jumps implying more than 100 m/s. Sum straight-line displacements only after they exceed the combined reported accuracy of the anchor and current fix. This provisional estimate can under- or overestimate actual distance, especially on curves or with drifting positions.
- Speed: show the maximum non-negative provider speed up to 100 m/s from valid fixes; missing or out-of-range speeds are not substituted. No provider-speed accuracy correction or derived speed is currently included.
- Live GPS speed uses the latest timestamped fix only while recording and receiving GPS. It requires a non-negative provider speed at most 100 m/s, horizontal accuracy greater than zero and at most 50 m, and a monotonic fix age between zero and five seconds. Older or out-of-order fixes do not replace newer ones; missing or stale speed is unavailable, not zero. The dashboard updates with the low-rate state stream and is not a certified speedometer.
- GNSS summaries report valid/rejected fix counts, gaps, and time covered by valid intervals. Distance remains unavailable until at least one valid interval exists; gaps are never interpolated.
- Mean speed is estimated distance divided by valid-interval duration, not total trip duration; thresholding can underestimate distance and speed. Stopped-time estimation classifies a fix only when provider speed plus reported speed accuracy is at most 0.5 m/s (stopped), or speed minus accuracy exceeds 0.5 m/s (moving). Count an interval only if both endpoints have the same classification and its positions and timestamps form a valid GPS interval. Missing accuracy, ambiguous fixes, transitions and GPS gaps are excluded; classified duration is shown separately. Endpoint classification cannot rule out movement between fixes.
- Elevation uses only valid position intervals whose endpoints have finite GPS altitude between -12,000 and 100,000 m and reported vertical accuracy greater than zero and at most 50 m. Missing or inaccurate altitude, position gaps and successive altitude jumps above 100 m/s break the altitude segment. An ascent or descent is counted only when the change since the altitude anchor exceeds the sum of endpoint vertical uncertainties. Report usable altitude-interval duration separately and no elevation values if there are no usable intervals. These provisional limits reduce but do not eliminate GPS altitude noise and can miss smaller elevation changes.
- Filtering: deterministic low-pass or complementary filters with explicit sample delta and reset on large time gaps.
- Events: the motion summary uses the longitudinal detector's provisional 0.25 g start and 0.15 g stop thresholds, 0.3 s minimum duration and 0.5 s maximum gap. Cooldown, position, speed context, quality and persistence remain to be implemented.
- Experimental motorcycle roll estimate: requires the saved mount orientation and stationary calibration with all three sensor identities. Stream only those sensors in timestamp/id order; pair gyro samples with preceding accelerometer and gravity samples at most 100 ms old, subtract the calibrated phone-frame gyro bias, rotate into the vehicle frame and combine integrated roll with gravity-derived roll. Rejected samples and gyro gaps over 250 ms split segments; a peak requires at least 50 accepted samples over one second. A provisional stability heuristic incorporates calibration quality, gravity magnitude, dynamic acceleration, pitch and cross-axis angular rate; it is capped at 0.5 and is neither a probability nor an accuracy guarantee. Insufficient data produces no angle. Sustained acceleration may contaminate the gravity estimate without detection, especially in turns. The result is not physically validated and must not be used for riding or safety decisions.

Thresholds and estimator parameters require simulation fixtures and physical validation before user-facing performance claims.

# Calibration and vehicle coordinates

## Vehicle frame

Use a right-handed coordinate frame consistently: X points forward, Y points left, Z points up. Store a unit quaternion that rotates vectors from phone coordinates into vehicle coordinates. Preserve each original Android vector unchanged and store transformed values in a separate processed stream.

Mount profiles are reusable configuration (vehicle kind, mount location, phone-top direction, optional custom quaternion). Calibration is tied to a mount profile and never silently reused after its orientation changes.

## Stationary calibration procedure

1. Require user confirmation that the vehicle is parked and stable.
2. Collect a bounded window of accelerometer, gyroscope and gravity samples.
3. Reject the attempt if streams are unavailable, too few samples arrive, or variance exceeds configured limits.
4. Estimate gyro bias from the stationary-window mean and report residual variance.
5. Estimate gravity direction and accelerometer offset only to the extent observable while stationary; do not claim independent estimation of all three-axis bias and gravity from an unexcited phone.
6. Initialize orientation from the selected mount profile and available rotation-vector data.
7. Persist the calibration, sample window summary, quality values and algorithm version; allow retry if quality is insufficient.

Thresholds must be tuned with test fixtures and physical devices; they are not yet established. User-facing calibration should report pass/fail and measured stability rather than silently accepting a low-quality result.

## Limitations

The accelerometer measures specific force; during vehicle motion it cannot alone separate gravity from dynamic acceleration. Phone orientation is not vehicle orientation unless the mount profile is correct and rigid. Calibration estimates are not certified physical measurements.

# Calibration and vehicle coordinates

## Vehicle frame

Use a right-handed coordinate frame consistently: X points forward, Y points left, Z points up. Store a unit quaternion that rotates vectors from phone coordinates into vehicle coordinates. Preserve each original Android vector unchanged and store transformed values in a separate processed stream.

Mount profiles are reusable configuration (vehicle kind, mount location, phone-top direction, optional custom quaternion). Calibration is tied to a mount profile and never silently reused after its orientation changes.

## Stationary calibration procedure

1. Require user confirmation that the vehicle is parked and stable.
2. Collect a five-second bounded window of accelerometer, gyroscope and gravity samples while the app remains in the foreground. Pair an accelerometer sample only with earlier gravity and gyro samples at most 100 ms old.
3. Reject the attempt if streams are unavailable, too few samples arrive, or variance exceeds configured limits.
4. Estimate gyro bias from the stationary-window mean and report residual variance.
5. Estimate gravity direction and accelerometer offset only to the extent observable while stationary; do not claim independent estimation of all three-axis bias and gravity from an unexcited phone.
6. Store the selected mount profile's explicit orientation with the trip; automatic orientation initialization is not implemented.
7. Persist the calibration, sensor identities, sample window summary, quality values and algorithm version; allow retry if quality is insufficient. Calibrations created before schema version 6 have unknown sensor identities and must not be assumed to match a recorded sensor.

Thresholds must be tuned with test fixtures and physical devices; they are not yet established. The UI reports acceptance or rejection and measured stability. Accepted calibrations are linked to subsequent trips only while the mount orientation revision is unchanged. The experimental lean estimate subtracts gyro bias only when all three sensor identities are known and match the recorded streams. Other calculated streams do not yet apply stored bias values.

## Limitations

The accelerometer measures specific force; during vehicle motion it cannot alone separate gravity from dynamic acceleration. Phone orientation is not vehicle orientation unless the mount profile is correct and rigid. Calibration estimates are not certified physical measurements.

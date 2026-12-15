# Physical-device validation protocol

These checks require an Android phone with a working GNSS receiver and enough free storage. Do not use a simulator to substitute for physical measurements. Record the device model, Android version, app build, sensor identities, permissions, battery level and available storage with the results. A successful build or unit test is not evidence that these checks passed.

## Preparation

- Install a debug APK on the device, grant only the requested permissions and confirm the foreground notification is visible during recording.
- Configure a vehicle and rigid mount while parked. Verify the phone-to-vehicle orientation, then run stationary calibration and record whether it was accepted and which sensors it used.
- Start the trip while the app is visible. Do not handle the phone while driving; a passenger may observe it, or inspect the results after stopping.

## Acquisition and interruption

1. With the vehicle stationary, record sensor availability and observed rates; compare requested and observed rates without assuming they match.
2. Record a short outdoor trip, turn the screen off, then return to the app and stop while parked. Check persisted GPS/IMU samples, time ordering, sample counters and the foreground notification.
3. Record an extended trip with the screen off. Capture duration, battery consumption, free storage before and after, dropped-sample counts, application errors and any device thermal warnings. Do not infer multi-hour reliability from a short run.
4. Repeat with temporary GNSS obstruction or loss. Confirm sensor recording continues, GPS gaps remain visible and no points are invented.
5. Test permission denial and revocation, then interruption and process recreation. Confirm an interrupted recording is identified rather than silently presented as complete. Force-stop, power loss and vendor power restrictions can prevent recovery or continued recording.
6. Exercise low-storage handling only on a device and test data that can safely be used for this purpose; confirm visible errors and verify saved data remain readable.

## Results and export

- Inspect trip history, motion summary, timelines and charts. Compare timestamps and sensor identities with exported raw data; check that gaps and unavailable values are not represented as measurements.
- Export GPX, CSV, JSON and ZIP through the local document picker. Check that the archive manifest hashes match the extracted files and that the GPX contains only real recorded fixes.
- Validate distance, speed and acceleration against independently recorded reference equipment when available, under controlled conditions. Record the reference uncertainty and conditions instead of claiming a precision from one trip.
- Treat motorcycle roll and its stability score as experimental. A controlled comparison with independently measured roll is required across turns, acceleration and braking before making accuracy claims. Do not use the estimate for riding or safety decisions.

Record pass/fail, observations, errors and device-specific restrictions for each step. Retest after changes to acquisition, storage, calibration or processing.

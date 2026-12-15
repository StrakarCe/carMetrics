package com.strakarce.carmetrics.core

typealias ExportRecords = ((Map<String, String?>) -> Unit) -> Unit

internal object ExportSchema {
    val columns = listOf(
        "record_type", "trip_id", "trip_state", "started_utc_ms", "started_elapsed_ns",
        "ended_utc_ms", "ended_elapsed_ns", "accepted_samples", "saved_samples",
        "dropped_samples", "error", "vehicle_id", "vehicle_name", "vehicle_kind",
        "mount_id", "mount_name", "mount_qw", "mount_qx", "mount_qy", "mount_qz",
        "calibration_id", "calibration_created_utc_ms", "calibration_sample_count",
        "calibration_duration_ns", "calibration_quality", "calibration_accel_x", "calibration_accel_y",
        "calibration_accel_z", "calibration_gravity_x", "calibration_gravity_y", "calibration_gravity_z",
        "calibration_gyro_x", "calibration_gyro_y", "calibration_gyro_z", "calibration_accel_deviation",
        "calibration_gyro_deviation", "calibration_algorithm",
        "calibration_accelerometer_key", "calibration_gravity_key", "calibration_gyroscope_key",
        "measurement_id", "elapsed_ns", "utc_ms", "sensor_key", "sensor_type", "sensor_name",
        "sensor_vendor", "sensor_version", "resolution", "max_range", "power_ma", "min_delay_us",
        "max_delay_us", "reporting_mode", "wake_up", "classification", "accuracy",
        "value_0", "value_1", "value_2", "value_3", "value_4", "values_le_hex",
        "latitude", "longitude", "altitude_m", "speed_mps", "bearing_deg", "horizontal_accuracy_m",
        "vertical_accuracy_m", "speed_accuracy_mps", "bearing_accuracy_deg", "provider",
    )
    val textColumns = setOf(
        "trip_id", "trip_state", "error", "vehicle_id", "vehicle_name", "vehicle_kind", "mount_id", "mount_name",
        "calibration_id", "calibration_algorithm", "calibration_accelerometer_key",
        "calibration_gravity_key", "calibration_gyroscope_key",
        "sensor_key", "sensor_name", "sensor_vendor", "classification", "values_le_hex", "provider",
    )
    val decimalColumns = setOf(
        "mount_qw", "mount_qx", "mount_qy", "mount_qz",
        "calibration_quality", "calibration_accel_x", "calibration_accel_y", "calibration_accel_z",
        "calibration_gravity_x", "calibration_gravity_y", "calibration_gravity_z",
        "calibration_gyro_x", "calibration_gyro_y", "calibration_gyro_z",
        "calibration_accel_deviation", "calibration_gyro_deviation",
        "resolution", "max_range", "power_ma", "value_0", "value_1", "value_2", "value_3",
        "value_4", "latitude", "longitude", "altitude_m", "speed_mps", "bearing_deg",
        "horizontal_accuracy_m", "vertical_accuracy_m", "speed_accuracy_mps", "bearing_accuracy_deg",
    )
    private val allowedColumns = columns.toSet()
    private val recordTypes = setOf("trip", "sensor", "raw", "gps")

    fun validate(row: Map<String, String?>) {
        require(row.keys.all { it in allowedColumns }) { "Unknown export column." }
        require(row["record_type"] in recordTypes) { "Unknown export record type." }
    }

    fun jsonString(value: String): String = buildString {
        append('"')
        for (character in value) {
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000c' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character.code < 0x20 || character.isSurrogate()) {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
        append('"')
    }
}

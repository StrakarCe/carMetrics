package com.strakarce.carmetrics.core

import java.io.Writer

object CsvWriter {
    val columns = listOf(
        "record_type", "trip_id", "trip_state", "started_utc_ms", "started_elapsed_ns",
        "ended_utc_ms", "ended_elapsed_ns", "accepted_samples", "saved_samples",
        "dropped_samples", "error", "vehicle_id", "vehicle_name", "vehicle_kind",
        "measurement_id", "elapsed_ns", "utc_ms", "sensor_key", "sensor_type", "sensor_name",
        "sensor_vendor", "sensor_version", "resolution", "max_range", "power_ma", "min_delay_us",
        "max_delay_us", "reporting_mode", "wake_up", "classification", "accuracy",
        "value_0", "value_1", "value_2", "value_3", "value_4", "values_le_hex",
        "latitude", "longitude", "altitude_m", "speed_mps", "bearing_deg", "horizontal_accuracy_m",
        "vertical_accuracy_m", "speed_accuracy_mps", "bearing_accuracy_deg", "provider",
    )
    private val textColumns = setOf(
        "trip_id", "trip_state", "error", "vehicle_id", "vehicle_name", "vehicle_kind",
        "sensor_key", "sensor_name", "sensor_vendor", "classification", "values_le_hex", "provider",
    )
    private val allowedColumns = columns.toSet()

    fun write(writer: Writer, records: ((Map<String, String?>) -> Unit) -> Unit): Long {
        writer.write(columns.joinToString(","))
        writer.write("\r\n")
        var count = 0L
        records { row ->
            require(row.keys.all { it in allowedColumns }) { "Unknown CSV column." }
            require(row["record_type"] in setOf("trip", "sensor", "raw", "gps")) {
                "Unknown CSV record type."
            }
            val line = columns.joinToString(",") { column ->
                val value = row[column]
                when {
                    value == null -> "\\N"
                    column in textColumns -> csvField(jsonString(value))
                    else -> csvField(value)
                }
            }
            writer.write(line)
            writer.write("\r\n")
            count++
        }
        return count
    }

    private fun csvField(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }

    private fun jsonString(value: String): String = buildString {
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

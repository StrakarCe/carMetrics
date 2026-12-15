package com.strakarce.carmetrics.core

import java.io.Writer

object CsvWriter {
    fun write(writer: Writer, records: ExportRecords): Long {
        writer.write(ExportSchema.columns.joinToString(","))
        writer.write("\r\n")
        var count = 0L
        records { row ->
            ExportSchema.validate(row)
            val line = ExportSchema.columns.joinToString(",") { column ->
                val value = row[column]
                when {
                    value == null -> "\\N"
                    column in ExportSchema.textColumns -> csvField(ExportSchema.jsonString(value))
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

}

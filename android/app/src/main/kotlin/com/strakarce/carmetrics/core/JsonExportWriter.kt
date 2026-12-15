package com.strakarce.carmetrics.core

import java.io.Writer

object JsonExportWriter {
    fun write(writer: Writer, records: ExportRecords): Long {
        writer.write("{\"format\":\"roadtrack-json-v1\",\"records\":[")
        var count = 0L
        records { row ->
            ExportSchema.validate(row)
            if (count > 0) writer.write(",")
            writer.write("{")
            var first = true
            for (column in ExportSchema.columns) {
                if (!row.containsKey(column)) continue
                if (!first) writer.write(",")
                first = false
                writer.write(ExportSchema.jsonString(column))
                writer.write(":")
                val value = row[column]
                val decimal = if (column in ExportSchema.decimalColumns) value?.toDoubleOrNull() else null
                when {
                    value == null -> writer.write("null")
                    decimal?.isFinite() == true -> writer.write(decimal.toString())
                    else -> writer.write(ExportSchema.jsonString(value))
                }
            }
            writer.write("}")
            count++
        }
        writer.write("]}\n")
        return count
    }
}

package com.strakarce.carmetrics.core

import java.io.Writer
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class GpxPoint(
    val elapsedNs: Long,
    val utcMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double?,
)

data class GpxExportResult(val writtenPoints: Long, val skippedPoints: Long)

object GpxWriter {
    fun write(writer: Writer, points: Sequence<GpxPoint>): GpxExportResult {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        var written = 0L
        var skipped = 0L
        var lastElapsedNs: Long? = null
        var segmentOpen = false
        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        writer.write("<gpx version=\"1.1\" creator=\"ROADTRACK\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        writer.write("<trk><name>ROADTRACK trip</name>\n")
        for (point in points) {
            if (
                point.elapsedNs < 0 ||
                !point.latitude.isFinite() || point.latitude !in -90.0..90.0 ||
                !point.longitude.isFinite() || point.longitude !in -180.0..180.0
            ) {
                skipped++
                if (segmentOpen) writer.write("</trkseg>\n")
                segmentOpen = false
                lastElapsedNs = null
                continue
            }
            require(point.altitudeM == null || point.altitudeM.isFinite()) {
                "A GPS altitude is not finite."
            }
            val previous = lastElapsedNs
            if (
                segmentOpen && previous != null &&
                (point.elapsedNs <= previous || point.elapsedNs - previous > MAX_GAP_NS)
            ) {
                writer.write("</trkseg>\n")
                segmentOpen = false
            }
            if (!segmentOpen) {
                writer.write("<trkseg>\n")
                segmentOpen = true
            }
            writer.write("<trkpt lat=\"${decimal(point.latitude)}\" lon=\"${decimal(point.longitude)}\">")
            point.altitudeM?.let { writer.write("<ele>${decimal(it)}</ele>") }
            writer.write("<time>${dateFormat.format(Date(point.utcMs))}</time></trkpt>\n")
            written++
            lastElapsedNs = point.elapsedNs
        }
        if (segmentOpen) writer.write("</trkseg>\n")
        writer.write("</trk></gpx>\n")
        return GpxExportResult(written, skipped)
    }

    private fun decimal(value: Double): String =
        BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    private const val MAX_GAP_NS = 15_000_000_000L
}

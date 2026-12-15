package com.strakarce.carmetrics.core

import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ArchiveExportResult(
    val writtenRows: Long,
    val writtenPoints: Long,
    val skippedPoints: Long,
)

object ArchiveWriter {
    fun write(
        output: OutputStream,
        writeJson: (Writer) -> Long,
        writeGpx: (Writer) -> GpxExportResult,
    ): ArchiveExportResult = ZipOutputStream(output).use { zip ->
        val (rows, jsonHash) = writeEntry(zip, "trip.json", writeJson)
        val (gpx, gpxHash) = writeEntry(zip, "track.gpx", writeGpx)
        zip.putNextEntry(ZipEntry("manifest.json"))
        val manifest = "{\"format\":\"roadtrack-archive-v1\"," +
            "\"sha256\":{\"trip.json\":\"$jsonHash\",\"track.gpx\":\"$gpxHash\"}," +
            "\"writtenRows\":\"$rows\",\"writtenPoints\":\"${gpx.writtenPoints}\"," +
            "\"skippedPoints\":\"${gpx.skippedPoints}\"}\n"
        zip.write(manifest.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        ArchiveExportResult(rows, gpx.writtenPoints, gpx.skippedPoints)
    }

    private fun <T> writeEntry(
        zip: ZipOutputStream,
        name: String,
        write: (Writer) -> T,
    ): Pair<T, String> {
        zip.putNextEntry(ZipEntry(name))
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = DigestOutputStream(NonClosingOutputStream(zip), digest)
        val result = OutputStreamWriter(stream, Charsets.UTF_8).buffered().use(write)
        zip.closeEntry()
        return result to hex(digest.digest())
    }

    private fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        val digits = "0123456789abcdef"
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }

    private class NonClosingOutputStream(private val delegate: OutputStream) : OutputStream() {
        override fun write(value: Int) = delegate.write(value)
        override fun write(bytes: ByteArray, offset: Int, length: Int) = delegate.write(bytes, offset, length)
        override fun flush() = delegate.flush()
        override fun close() = flush()
    }
}

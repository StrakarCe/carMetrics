package com.strakarce.carmetrics.core

import com.strakarce.carmetrics.StorageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.io.StringReader
import java.io.StringWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import kotlin.math.PI

class TelemetryMathTest {
    @Test
    fun liveDurationRequiresAValidMonotonicStart() {
        assertEquals(1234L, elapsedDurationMs(10_000_000L, 1_244_000_000L))
        assertNull(elapsedDurationMs(null, 10))
        assertNull(elapsedDurationMs(-1, 10))
        assertNull(elapsedDurationMs(11, 10))
    }

    @Test
    fun storageWarningStartsBelowTheFreeSpaceThreshold() {
        assertTrue(StorageStatus(StorageStatus.WARNING_BYTES - 1, null).isLow)
        assertFalse(StorageStatus(StorageStatus.WARNING_BYTES, null).isLow)
        assertFalse(StorageStatus(null, "unavailable").isLow)
    }

    @Test
    fun liveGpsSpeedRequiresARecentUsableFix() {
        assertEquals(12.0, liveGpsSpeedMps(12.0, 5.0, 1_000_000_000L, 6_000_000_000L)!!, 0.0)
        assertEquals(0.0, liveGpsSpeedMps(0.0, 50.0, 1, 1)!!, 0.0)
        assertNull(liveGpsSpeedMps(12.0, 5.0, 1, 5_000_000_002L))
        assertNull(liveGpsSpeedMps(12.0, 5.0, 2, 1))
        assertNull(liveGpsSpeedMps(null, 5.0, 1, 1))
        assertNull(liveGpsSpeedMps(Double.NaN, 5.0, 1, 1))
        assertNull(liveGpsSpeedMps(-1.0, 5.0, 1, 1))
        assertNull(liveGpsSpeedMps(101.0, 5.0, 1, 1))
        assertNull(liveGpsSpeedMps(5.0, null, 1, 1))
        assertNull(liveGpsSpeedMps(5.0, 51.0, 1, 1))
    }

    @Test
    fun leanSummaryRequiresAStableSegmentAndCorrectsGyroscopeBias() {
        val radians = Math.toRadians(20.0)
        val gravity = Vec3(0.0, STANDARD_GRAVITY * kotlin.math.sin(radians), STANDARD_GRAVITY * kotlin.math.cos(radians))
        val bias = Vec3(0.02, 0.0, 0.0)
        val calculator = LeanSummaryCalculator(Quaternion.IDENTITY, bias, 0.9)
        for (index in 0..60) {
            val time = index * 20_000_000L
            calculator.addGravity(time, gravity)
            calculator.addAcceleration(time, gravity)
            calculator.addGyroscope(time, bias)
        }
        val stable = calculator.summary()
        assertEquals(20.0, stable.maxAbsoluteDegrees!!, 1e-8)
        assertEquals(0.5, stable.peakQuality!!, 1e-8)
        assertEquals(61L, stable.validSamples)
        val next = 1_220_000_000L
        calculator.addGravity(next, gravity)
        calculator.addAcceleration(next, gravity + Vec3(5.0, 0.0, 0.0))
        calculator.addGyroscope(next, bias)
        assertEquals(1L, calculator.summary().rejectedSamples)
        assertEquals(1L, calculator.summary().gaps)
    }

    @Test
    fun leanSummaryDoesNotInventValuesForShortOrInvalidSegments() {
        val calculator = LeanSummaryCalculator(Quaternion.IDENTITY, Vec3.ZERO, 1.0)
        val gravity = Vec3(0.0, 0.0, STANDARD_GRAVITY)
        for (index in 0..20) {
            val time = index * 20_000_000L
            calculator.addGravity(time, gravity)
            calculator.addAcceleration(time, gravity)
            calculator.addGyroscope(time, Vec3.ZERO)
        }
        calculator.addGravity(500_000_000, Vec3.ZERO)
        calculator.addAcceleration(500_000_000, Vec3.ZERO)
        calculator.addGyroscope(500_000_000, Vec3.ZERO)
        assertNull(calculator.summary().maxAbsoluteDegrees)
        assertNull(calculator.summary().peakQuality)
        assertEquals(1L, calculator.summary().rejectedSamples)
    }

    @Test
    fun leanSummaryDoesNotBridgeGyroscopeGaps() {
        val calculator = LeanSummaryCalculator(Quaternion.IDENTITY, Vec3.ZERO, 1.0)
        val gravity = Vec3(0.0, 0.0, STANDARD_GRAVITY)
        for (index in 0..79) {
            val time = index * 20_000_000L + if (index >= 40) 300_000_000L else 0L
            calculator.addGravity(time, gravity)
            calculator.addAcceleration(time, gravity)
            calculator.addGyroscope(time, Vec3.ZERO)
        }
        assertNull(calculator.summary().maxAbsoluteDegrees)
        assertEquals(1L, calculator.summary().gaps)
        assertEquals(80L, calculator.summary().validSamples)
    }

    @Test
    fun timelineMergeOrdersTiesAndKeepsBoundedPages() {
        fun record(time: Long, source: Int, id: Long) = TimelineRecord(
            TimelineCursor(time, source, id), null, null, null, null, null, null, null, null, null,
        )
        val sensors = listOf(record(10, 0, 1), record(10, 0, 2), record(20, 0, 3))
        val gps = listOf(record(10, 1, 1), record(15, 1, 2))
        val first = TimelinePages.merge(sensors, gps, 3)
        assertEquals(
            listOf(TimelineCursor(10, 0, 1), TimelineCursor(10, 0, 2), TimelineCursor(10, 1, 1)),
            first.rows.map { it.cursor },
        )
        assertTrue(first.hasMore)
        val last = TimelinePages.merge(sensors.drop(2), gps.drop(1), 3)
        assertEquals(listOf(TimelineCursor(15, 1, 2), TimelineCursor(20, 0, 3)), last.rows.map { it.cursor })
        assertFalse(last.hasMore)
    }

    @Test
    fun motionSummaryRotatesGravityCorrectedSamplesAndRejectsStaleGravity() {
        val rotation = Quaternion.fromAxisAngle(Vec3(0.0, 0.0, 1.0), PI / 2)
        val calculator = MotionSummaryCalculator(rotation, maximumGravityAgeNs = 100)
        calculator.addAcceleration(1, Vec3(0.0, 0.0, STANDARD_GRAVITY))
        calculator.addGravity(10, Vec3(0.0, 0.0, STANDARD_GRAVITY))
        calculator.addAcceleration(20, Vec3(STANDARD_GRAVITY, 0.0, STANDARD_GRAVITY))
        calculator.addAcceleration(111, Vec3(STANDARD_GRAVITY, 0.0, STANDARD_GRAVITY))
        val summary = calculator.finish()
        assertEquals(1L, summary.validSamples)
        assertEquals(2L, summary.rejectedSamples)
        assertEquals(1.0, summary.maxLateralG!!, 1e-9)
        assertEquals(0.0, summary.maxVerticalG!!, 1e-9)
        assertEquals(1.0, summary.maxTotalG!!, 1e-9)
        assertEquals(0.0, summary.maxAccelerationG!!, 1e-9)
    }

    @Test
    fun motionSummaryReportsAbsoluteGravityCorrectedVerticalPeak() {
        val calculator = MotionSummaryCalculator(Quaternion.IDENTITY)
        calculator.addGravity(0, Vec3(0.0, 0.0, STANDARD_GRAVITY))
        calculator.addAcceleration(1, Vec3(0.0, 0.0, 0.5 * STANDARD_GRAVITY))
        assertEquals(0.5, calculator.finish().maxVerticalG!!, 1e-9)
        assertNull(MotionSummaryCalculator(Quaternion.IDENTITY).finish().maxVerticalG)
    }

    @Test
    fun motionEventsDoNotBridgeMissingGravity() {
        val calculator = MotionSummaryCalculator(Quaternion.IDENTITY, maximumGravityAgeNs = 1_000_000_000)
        val gravity = Vec3(0.0, 0.0, STANDARD_GRAVITY)
        calculator.addGravity(0, gravity)
        calculator.addAcceleration(0, Vec3(3.0, 0.0, STANDARD_GRAVITY))
        calculator.addAcceleration(200_000_000, Vec3(3.0, 0.0, STANDARD_GRAVITY))
        calculator.addAcceleration(400_000_000, Vec3(3.0, 0.0, STANDARD_GRAVITY))
        calculator.addGravity(500_000_000, null)
        calculator.addAcceleration(600_000_000, Vec3(3.0, 0.0, STANDARD_GRAVITY))
        calculator.addGravity(700_000_000, gravity)
        calculator.addAcceleration(700_000_000, Vec3(3.0, 0.0, STANDARD_GRAVITY))
        val summary = calculator.finish()
        assertEquals(4L, summary.validSamples)
        assertEquals(1L, summary.rejectedSamples)
        assertEquals(1L, summary.accelerationEvents)
        assertEquals(0L, summary.brakingEvents)
    }

    @Test
    fun calibrationWindowDoesNotPairStaleOrReversedSensorData() {
        val window = StationaryWindow(maximumAgeNs = 10, maximumSamples = 2)
        val gravity = Vec3(0.0, 0.0, STANDARD_GRAVITY)
        window.add(CalibrationSensor.GRAVITY, 10, gravity)
        window.add(CalibrationSensor.GYROSCOPE, 10, Vec3.ZERO)
        window.add(CalibrationSensor.ACCELEROMETER, 21, gravity)
        assertTrue(window.snapshot().isEmpty())
        window.add(CalibrationSensor.GRAVITY, 30, gravity)
        window.add(CalibrationSensor.GYROSCOPE, 30, Vec3.ZERO)
        window.add(CalibrationSensor.ACCELEROMETER, 31, gravity)
        assertEquals(1, window.snapshot().size)
        assertEquals(31L, window.snapshot().single().elapsedNs)
        assertThrows(IllegalArgumentException::class.java) {
            window.add(CalibrationSensor.ACCELEROMETER, 30, gravity)
        }
        assertThrows(IllegalArgumentException::class.java) {
            window.add(CalibrationSensor.GYROSCOPE, 32, Vec3(Double.NaN, 0.0, 0.0))
        }
    }

    @Test
    fun mountRequiresAValidVehicleAndNormalizesItsOrientation() {
        val mount = MountProfileInput.validated(" Dashboard ", "v1", listOf(2.0, 0.0, 0.0, 0.0))
        assertEquals("Dashboard", mount.name)
        assertEquals(Quaternion.IDENTITY, mount.phoneToVehicle)
        for (rotation in listOf(
            emptyList(),
            listOf(0.0, 0.0, 0.0, 0.0),
            listOf(Double.NaN, 0.0, 0.0, 1.0),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                MountProfileInput.validated("Mount", "v1", rotation)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            MountProfileInput.validated("Mount", null, listOf(1.0, 0.0, 0.0, 0.0))
        }
    }

    @Test
    fun archiveIncludesVerifiableJsonAndGpx() {
        val output = ByteArrayOutputStream()
        val result = ArchiveWriter.write(
            output,
            writeJson = { writer ->
                JsonExportWriter.write(writer) { emit ->
                    emit(mapOf("record_type" to "trip", "trip_id" to "t"))
                }
            },
            writeGpx = { writer ->
                GpxWriter.write(
                    writer,
                    sequenceOf(GpxPoint(0, 1000, 1.0, 2.0, null), GpxPoint(1, 1001, 100.0, 2.0, null)),
                )
            },
        )
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        assertEquals(ArchiveExportResult(1, 1, 1), result)
        assertEquals(setOf("trip.json", "track.gpx", "manifest.json"), entries.keys)
        val manifest = entries.getValue("manifest.json").toString(Charsets.UTF_8)
        for (name in listOf("trip.json", "track.gpx")) {
            val digest = MessageDigest.getInstance("SHA-256").digest(entries.getValue(name))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertTrue(manifest.contains("\"$name\":\"$digest\""))
        }
        assertTrue(entries.getValue("trip.json").toString(Charsets.UTF_8).contains("\"trip_id\":\"t\""))
        assertTrue(entries.getValue("track.gpx").toString(Charsets.UTF_8).contains("<trkpt"))
        assertTrue(manifest.contains("\"writtenPoints\":\"1\""))
        assertTrue(manifest.contains("\"skippedPoints\":\"1\""))
    }

    @Test
    fun archivePropagatesWriteFailures() {
        assertThrows(IOException::class.java) {
            ArchiveWriter.write(
                ByteArrayOutputStream(),
                writeJson = { throw IOException("write failed") },
                writeGpx = { GpxExportResult(0, 0) },
            )
        }
    }

    @Test
    fun jsonExportPreservesIntegerPrecisionNullsAndRawBytes() {
        val output = StringWriter()
        val count = JsonExportWriter.write(output) { emit ->
            emit(
                mapOf(
                    "record_type" to "trip",
                    "trip_id" to "t",
                    "started_elapsed_ns" to "9007199254740993",
                    "error" to null,
                    "mount_name" to "Dashboard",
                    "mount_qw" to "1.0",
                    "calibration_id" to "c1",
                    "calibration_sample_count" to "120",
                    "calibration_gyro_x" to "0.01",
                    "calibration_algorithm" to "stationary-v1",
                    "calibration_gyroscope_key" to "gyro|vendor",
                ),
            )
            emit(
                mapOf(
                    "record_type" to "raw",
                    "sensor_name" to "A\n\"B\"",
                    "value_0" to "-1.25",
                    "value_1" to "Infinity",
                    "value_2" to null,
                    "values_le_hex" to "0000803f",
                ),
            )
        }
        val expected = """{"format":"roadtrack-json-v1","records":[""" +
            """{"record_type":"trip","trip_id":"t","started_elapsed_ns":"9007199254740993","error":null,"mount_name":"Dashboard","mount_qw":1.0,"calibration_id":"c1","calibration_sample_count":"120","calibration_gyro_x":0.01,"calibration_algorithm":"stationary-v1","calibration_gyroscope_key":"gyro|vendor"},""" +
            """{"record_type":"raw","sensor_name":"A\n\"B\"","value_0":-1.25,"value_1":"Infinity","value_2":null,"values_le_hex":"0000803f"}]}""" +
            "\n"
        assertEquals(2L, count)
        assertEquals(expected, output.toString())
    }

    @Test
    fun csvExportPreservesNullsRawVectorsAndUnsafeText() {
        val output = StringWriter()
        val count = CsvWriter.write(output) { emit ->
            emit(
                mapOf(
                    "record_type" to "raw",
                    "sensor_name" to "=2+2,\n\"quoted\"",
                    "sensor_vendor" to "",
                    "value_0" to "-1.0",
                    "values_le_hex" to "0000803f",
                ),
            )
            emit(mapOf("record_type" to "raw", "value_0" to "1.0", "values_le_hex" to null))
        }

        val lines = output.toString().split("\r\n")
        val headers = parseCsvLine(lines[0])
        val first = headers.zip(parseCsvLine(lines[1])).toMap()
        val legacy = headers.zip(parseCsvLine(lines[2])).toMap()
        assertEquals(2L, count)
        assertEquals("\"=2+2,\\n\\\"quoted\\\"\"", first["sensor_name"])
        assertEquals("\"\"", first["sensor_vendor"])
        assertEquals("-1.0", first["value_0"])
        assertEquals("\"0000803f\"", first["values_le_hex"])
        assertEquals("\\N", first["value_1"])
        assertEquals("\\N", legacy["values_le_hex"])
        assertEquals(headers.size, parseCsvLine(lines[1]).size)
    }

    private fun parseCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var index = 0
        var quoted = false
        while (index < line.length) {
            val char = line[index]
            when {
                char == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    fields.add(field.toString())
                    field.setLength(0)
                }
                else -> field.append(char)
            }
            index++
        }
        assertFalse(quoted)
        fields.add(field.toString())
        return fields
    }

    @Test
    fun gpxExportPreservesGapsAndReportsInvalidPoints() {
        val points = sequenceOf(
            GpxPoint(0, 1_000, 0.00000001, 2.0, null),
            GpxPoint(1_000_000_000, 2_000, 91.0, 2.0, null),
            GpxPoint(2_000_000_000, 3_000, 1.0, 2.0, 42.5),
            GpxPoint(30_000_000_000, 4_000, 3.0, 2.0, null),
            GpxPoint(31_000_000_000, 5_000, 4.0, 2.0, null),
        )
        val output = StringWriter()
        val result = GpxWriter.write(output, points)
        val xml = output.toString()
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))

        assertEquals(GpxExportResult(4, 1), result)
        assertEquals("gpx", document.documentElement.tagName)
        assertEquals("1.1", document.documentElement.getAttribute("version"))
        assertEquals("http://www.topografix.com/GPX/1/1", document.documentElement.getAttribute("xmlns"))
        assertEquals(3, document.getElementsByTagName("trkseg").length)
        assertEquals(4, document.getElementsByTagName("trkpt").length)
        assertTrue(xml.contains("lat=\"0.00000001\""))
        assertTrue(xml.contains("<ele>42.5</ele>"))
        assertTrue(xml.contains("1970-01-01T00:00:01.000Z"))
    }

    @Test
    fun gpxExportRejectsNonFiniteAltitude() {
        assertThrows(IllegalArgumentException::class.java) {
            GpxWriter.write(
                StringWriter(),
                sequenceOf(GpxPoint(0, 0, 0.0, 0.0, Double.NaN)),
            )
        }
    }

    @Test
    fun vehicleProfileInputTrimsNameAndRejectsUnsupportedKinds() {
        assertEquals(VehicleProfileInput("Roadster", "car"), VehicleProfileInput.validated(" Roadster ", "car"))
        assertEquals(
            VehicleProfileInput("Bike", "motorcycle"),
            VehicleProfileInput.validated("Bike", "motorcycle"),
        )
        for ((name, kind) in listOf("" to "car", "a".repeat(81) to "car", "Bike" to "truck")) {
            assertThrows(IllegalArgumentException::class.java) {
                VehicleProfileInput.validated(name, kind)
            }
        }
    }

    @Test
    fun gnssDistanceAccumulatesMovementBeyondPositionUncertainty() {
        val statistics = GnssStatistics()
        statistics.add(GnssFix(0, 0.0, 0.0, 2.0, null))
        statistics.add(GnssFix(1_000_000_000, 0.0, 0.00001, 2.0, 3.0))
        statistics.add(GnssFix(5_000_000_000, 0.0, 0.0001, 2.0, 4.0))

        val summary = statistics.summary()
        assertEquals(11.12, summary.distanceM!!, 0.1)
        assertEquals(11.12 / 5.0, summary.meanCoveredSpeedMps!!, 0.02)
        assertEquals(5_000L, summary.coveredDurationMs)
        assertEquals(4.0, summary.maxProviderSpeedMps!!, 0.0)
        assertEquals(3L, summary.validFixes)
        assertEquals(0L, summary.gaps)
    }

    @Test
    fun gnssSummaryDoesNotBridgeInvalidOrMissingFixes() {
        val statistics = GnssStatistics()
        statistics.add(GnssFix(0, 0.0, 0.0, 3.0, null))
        statistics.add(GnssFix(1_000_000_000, 0.0, 0.001, null, null))
        statistics.add(GnssFix(2_000_000_000, 0.0, 0.002, 3.0, null))
        statistics.add(GnssFix(30_000_000_000, 0.0, 0.003, 3.0, null))

        val summary = statistics.summary()
        assertNull(summary.distanceM)
        assertNull(summary.maxProviderSpeedMps)
        assertNull(summary.meanCoveredSpeedMps)
        assertNull(summary.stoppedDurationMs)
        assertEquals(1L, summary.rejectedFixes)
        assertEquals(2L, summary.gaps)
        assertEquals(0L, summary.coveredDurationMs)
    }

    @Test
    fun gnssRejectsTimeReversalAndImplausiblePositionJumps() {
        val statistics = GnssStatistics()
        statistics.add(GnssFix(10_000_000_000, 0.0, 0.0, 1.0, null))
        statistics.add(GnssFix(9_000_000_000, 0.0, 0.0, 1.0, null))
        statistics.add(GnssFix(10_000_000_000, 0.0, 1.0, 1.0, null))

        assertNull(statistics.summary().distanceM)
        assertEquals(2L, statistics.summary().gaps)
    }

    @Test
    fun gnssHandlesDateLineAndDoesNotReportInvalidProviderSpeed() {
        val statistics = GnssStatistics()
        statistics.add(GnssFix(0, 0.0, 179.9999, 1.0, Double.POSITIVE_INFINITY))
        statistics.add(GnssFix(5_000_000_000, 0.0, -179.9999, 1.0, 101.0))

        assertEquals(22.24, statistics.summary().distanceM!!, 0.2)
        assertNull(statistics.summary().maxProviderSpeedMps)
        assertEquals(0L, statistics.summary().gaps)
    }

    @Test
    fun gnssStationaryIntervalIsZeroOnlyWhenFixesAreUsable() {
        val statistics = GnssStatistics()
        statistics.add(GnssFix(0, 0.0, 0.0, 0.0, null))
        assertNull(statistics.summary().distanceM)
        statistics.add(GnssFix(1_000_000_000, 0.0, 0.0, 2.0, null))
        statistics.add(GnssFix(2_000_000_000, 0.0, 0.0, 2.0, null))
        assertEquals(0.0, statistics.summary().distanceM!!, 0.0)
        assertEquals(1L, statistics.summary().rejectedFixes)
    }

    @Test
    fun gnssStoppedTimeExcludesGapsTransitionsAndUncertainSpeeds() {
        val statistics = GnssStatistics()
        fun add(seconds: Long, speed: Double?, accuracy: Double?) = statistics.add(
            GnssFix(seconds * 1_000_000_000L, 0.0, 0.0, 2.0, speed, accuracy),
        )
        add(0, 0.1, 0.2)
        add(2, 0.2, 0.2)
        add(3, 0.4, 0.3)
        add(4, 2.0, 0.2)
        add(5, 2.0, 0.2)
        add(6, null, null)
        add(30, 0.1, 0.1)
        val summary = statistics.summary()
        assertEquals(2_000L, summary.stoppedDurationMs)
        assertEquals(3_000L, summary.speedCoveredDurationMs)
        assertEquals(1L, summary.gaps)
        assertEquals(0.0, summary.meanCoveredSpeedMps!!, 0.0)
    }

    @Test
    fun gnssElevationRejectsMissingAccuracyGapsAndAltitudeSpikes() {
        val statistics = GnssStatistics()
        fun add(seconds: Long, altitude: Double?, accuracy: Double?) = statistics.add(
            GnssFix(
                seconds * 1_000_000_000L, 0.0, 0.0, 2.0, null,
                altitudeM = altitude, verticalAccuracyM = accuracy,
            ),
        )
        add(0, 100.0, 3.0)
        assertNull(statistics.summary().ascentM)
        add(1, 102.0, 3.0)
        add(2, 108.0, 3.0)
        add(3, 99.0, 3.0)
        add(4, 101.0, null)
        add(5, 200.0, 3.0)
        add(6, 209.0, 3.0)
        add(30, 250.0, 3.0)
        add(31, 9999.0, 3.0)
        add(32, 9998.0, 3.0)
        val summary = statistics.summary()
        assertEquals(17.0, summary.ascentM!!, 0.0)
        assertEquals(9.0, summary.descentM!!, 0.0)
        assertEquals(5_000L, summary.altitudeCoveredDurationMs)
    }

    @Test
    fun closingIngestionWaitsForAnInFlightSample() {
        val gate = IngestionGate()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closeStarted = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val samples = AtomicInteger()
        gate.open()
        val producer = Thread {
            gate.runIfOpen {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                samples.incrementAndGet()
            }
        }
        val closer = Thread {
            closeStarted.countDown()
            gate.close()
            closed.countDown()
        }
        producer.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            closer.start()
            assertTrue(closeStarted.await(5, TimeUnit.SECONDS))
            assertFalse(closed.await(100, TimeUnit.MILLISECONDS))
        } finally {
            release.countDown()
            producer.join(5_000)
            if (closer.isAlive) closer.join(5_000)
        }
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        gate.runIfOpen { samples.incrementAndGet() }
        assertEquals(1, samples.get())
        assertFalse(gate.isOpen)
        assertFalse(gate.close())
    }

    @Test
    fun rawSensorVectorRoundTripsAllComponents() {
        val values = floatArrayOf(1f, -2f, 3f, 4f, 5f, 6f, 7f)

        assertArrayEquals(values, RawValuesCodec.decode(RawValuesCodec.encode(values)), 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rawSensorVectorRejectsTruncatedBinaryData() {
        RawValuesCodec.decode(byteArrayOf(1, 2, 3))
    }

    @Test
    fun quaternionRotatesPhoneAxesIntoVehicleFrame() {
        val rotation = Quaternion.fromAxisAngle(Vec3(0.0, 0.0, 1.0), PI / 2.0)

        val result = rotation.rotate(Vec3(1.0, 0.0, 0.0))

        assertEquals(0.0, result.x, 1e-10)
        assertEquals(1.0, result.y, 1e-10)
        assertEquals(0.0, result.z, 1e-10)
    }

    @Test
    fun stationaryCalibrationAcceptsStableWindowAndRejectsShortWindow() {
        val samples = (0..100).map { index ->
            StationarySample(
                elapsedNs = index * 10_000_000L,
                acceleration = Vec3(0.0, 0.0, STANDARD_GRAVITY),
                gravity = Vec3(0.0, 0.0, STANDARD_GRAVITY),
                gyroscope = Vec3(0.01, 0.0, 0.0),
            )
        }

        val result = CalibrationEngine.calibrate(samples)
        val tooShort = CalibrationEngine.calibrate(samples.take(10))

        assertTrue(result.accepted)
        assertEquals(0.01, result.gyroscopeBias!!.x, 1e-12)
        assertFalse(tooShort.accepted)
        assertNull(tooShort.gyroscopeBias)
    }

    @Test
    fun stationaryCalibrationRejectsConstantRotationAndInvalidGravity() {
        val samples = (0..100).map { index ->
            StationarySample(
                elapsedNs = index * 10_000_000L,
                acceleration = Vec3(0.0, 0.0, STANDARD_GRAVITY),
                gravity = Vec3(0.0, 0.0, STANDARD_GRAVITY),
                gyroscope = Vec3(0.0, 0.0, 0.2),
            )
        }

        assertFalse(CalibrationEngine.calibrate(samples).accepted)
        assertFalse(
            CalibrationEngine.calibrate(
                samples.map { it.copy(gravity = Vec3.ZERO, gyroscope = Vec3.ZERO) },
            ).accepted,
        )
    }

    @Test
    fun accelerationSeparatesGravityAndReportsGForce() {
        val result = AccelerationProcessor.process(
            accelerationPhoneMps2 = Vec3(STANDARD_GRAVITY, 0.0, STANDARD_GRAVITY),
            gravityPhoneMps2 = Vec3(0.0, 0.0, STANDARD_GRAVITY),
            phoneToVehicle = Quaternion.IDENTITY,
        )

        assertEquals(0.0, result.linearVehicleMps2.y, 1e-12)
        assertEquals(1.0, result.gForce.x, 1e-12)
        assertEquals(1.0, result.totalG, 1e-12)
    }

    @Test
    fun lowPassFilterResetsAfterTimestampGap() {
        val filter = LowPassFilter(timeConstantSeconds = 1.0)
        filter.add(Vec3.ZERO, 1_000_000_000)
        val smoothed = filter.add(Vec3(1.0, 0.0, 0.0), 1_100_000_000)
        val afterGap = filter.add(Vec3(4.0, 0.0, 0.0), 2_000_000_000)

        assertTrue(smoothed.x in 0.0..1.0)
        assertEquals(4.0, afterGap.x, 1e-12)
    }

    @Test
    fun longitudinalDetectorUsesHysteresisAndMinimumDuration() {
        val detector = LongitudinalEventDetector(
            startThresholdMps2 = 2.0,
            stopThresholdMps2 = 1.0,
            minimumDurationNs = 300_000_000,
        )

        assertNull(detector.add(0, -2.5))
        assertNull(detector.add(200_000_000, -1.5))
        val event = detector.add(400_000_000, -0.5)

        assertNotNull(event)
        assertEquals("braking", event!!.kind)
        assertEquals(-2.5, event.peakLongitudinalMps2, 1e-12)
        assertEquals(400_000_000, event.durationNs)
    }

    @Test
    fun longitudinalDetectorDiscardsShortImpulseAndFlushesOpenEvent() {
        val detector = LongitudinalEventDetector(2.0, 1.0, 300_000_000)

        assertNull(detector.add(0, 3.0))
        assertNull(detector.add(100_000_000, 0.0))
        assertNull(detector.add(200_000_000, 3.0))
        assertNull(detector.add(600_000_000, 2.5))
        val event = detector.flush()

        assertEquals("acceleration", event?.kind)
        assertEquals(400_000_000L, event?.durationNs)
        assertNull(detector.flush())
    }

    @Test
    fun longitudinalDetectorDoesNotBridgeMissingSamples() {
        val detector = LongitudinalEventDetector(2.0, 1.0, 300_000_000, 500_000_000)

        assertNull(detector.add(0, -3.0))
        assertNull(detector.add(1_000_000_000, -3.0))
        assertNull(detector.add(1_100_000_000, 0.0))
    }
}

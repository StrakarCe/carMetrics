package com.strakarce.carmetrics.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class LeanSummary(
    val maxAbsoluteDegrees: Double?,
    val peakQuality: Double?,
    val validSamples: Long,
    val rejectedSamples: Long,
    val gaps: Long,
)

class LeanSummaryCalculator(
    private val orientation: Quaternion,
    private val gyroscopeBias: Vec3,
    private val calibrationQuality: Double,
) {
    private data class TimedVector(val elapsedNs: Long, val value: Vec3)

    private var acceleration: TimedVector? = null
    private var gravity: TimedVector? = null
    private var lastTime: Long? = null
    private var estimate: Double? = null
    private var segmentStart = 0L
    private var segmentSamples = 0
    private var segmentPeak = 0.0
    private var segmentPeakQuality = 0.0
    private var peak: Double? = null
    private var peakQuality: Double? = null
    private var valid = 0L
    private var rejected = 0L
    private var gaps = 0L

    init {
        orientation.normalized()
        require(gyroscopeBias.isFinite())
        require(calibrationQuality.isFinite() && calibrationQuality in 0.0..1.0)
    }

    fun addAcceleration(elapsedNs: Long, value: Vec3?) {
        acceleration = timed(elapsedNs, value)
    }

    fun addGravity(elapsedNs: Long, value: Vec3?) {
        gravity = timed(elapsedNs, value)
    }

    fun addGyroscope(elapsedNs: Long, value: Vec3?) {
        val accel = acceleration
        val grav = gravity
        if (
            elapsedNs < 0 || value == null || !value.isFinite() ||
            accel == null || grav == null ||
            elapsedNs < accel.elapsedNs || elapsedNs - accel.elapsedNs > MAX_SENSOR_AGE_NS ||
            elapsedNs < grav.elapsedNs || elapsedNs - grav.elapsedNs > MAX_SENSOR_AGE_NS
        ) {
            reject()
            return
        }
        val vehicleGravity = orientation.rotate(grav.value)
        if (vehicleGravity.magnitude() == 0.0) {
            reject()
            return
        }
        val vehicleGyro = orientation.rotate(value - gyroscopeBias)
        val (measuredRoll, pitch) = estimateTiltRadians(vehicleGravity)
        val dynamicAcceleration = (accel.value - grav.value).magnitude()
        val gravityError = abs(vehicleGravity.magnitude() - STANDARD_GRAVITY)
        val crossRate = sqrt(vehicleGyro.y * vehicleGyro.y + vehicleGyro.z * vehicleGyro.z)
        val stability = minOf(
            calibrationQuality,
            (1.0 - dynamicAcceleration / (0.3 * STANDARD_GRAVITY)).coerceIn(0.0, 1.0),
            (1.0 - gravityError / (0.2 * STANDARD_GRAVITY)).coerceIn(0.0, 1.0),
            (1.0 - abs(pitch) / (PI / 4)).coerceIn(0.0, 1.0),
            (1.0 - crossRate).coerceIn(0.0, 1.0),
        ).coerceAtMost(0.5)
        if (stability < MINIMUM_QUALITY) {
            reject()
            return
        }
        val previousTime = lastTime
        val previousEstimate = estimate
        val angle = if (previousTime == null || previousEstimate == null) {
            beginSegment(elapsedNs)
            measuredRoll
        } else {
            val delta = elapsedNs - previousTime
            if (delta <= 0) {
                reject()
                return
            }
            if (delta > MAX_GYRO_GAP_NS) {
                gaps++
                beginSegment(elapsedNs)
                measuredRoll
            } else {
                val dt = delta / 1_000_000_000.0
                val rollRate = vehicleGyro.x +
                    sin(previousEstimate) * tan(pitch) * vehicleGyro.y +
                    cos(previousEstimate) * tan(pitch) * vehicleGyro.z
                val predicted = wrap(previousEstimate + rollRate * dt)
                val correction = (1.0 - exp(-dt / 2.0)) * wrap(measuredRoll - predicted)
                wrap(predicted + correction)
            }
        }
        lastTime = elapsedNs
        estimate = angle
        valid++
        segmentSamples++
        val absoluteDegrees = Math.toDegrees(abs(angle))
        if (absoluteDegrees >= segmentPeak) {
            segmentPeak = absoluteDegrees
            segmentPeakQuality = stability
        }
        if (
            segmentSamples >= MINIMUM_SEGMENT_SAMPLES &&
            elapsedNs - segmentStart >= MINIMUM_SEGMENT_NS &&
            (peak == null || segmentPeak > peak!!)
        ) {
            peak = segmentPeak
            peakQuality = segmentPeakQuality
        }
    }

    fun summary(): LeanSummary = LeanSummary(peak, peakQuality, valid, rejected, gaps)

    private fun timed(elapsedNs: Long, value: Vec3?): TimedVector? =
        if (elapsedNs >= 0 && value != null && value.isFinite()) TimedVector(elapsedNs, value) else null

    private fun beginSegment(elapsedNs: Long) {
        segmentStart = elapsedNs
        segmentSamples = 0
        segmentPeak = 0.0
        segmentPeakQuality = 0.0
    }

    private fun reject() {
        rejected++
        if (lastTime != null) gaps++
        lastTime = null
        estimate = null
    }

    private fun wrap(angle: Double): Double = kotlin.math.atan2(sin(angle), cos(angle))

    private companion object {
        const val MAX_SENSOR_AGE_NS = 100_000_000L
        const val MAX_GYRO_GAP_NS = 250_000_000L
        const val MINIMUM_SEGMENT_NS = 1_000_000_000L
        const val MINIMUM_SEGMENT_SAMPLES = 50
        const val MINIMUM_QUALITY = 0.1
    }
}

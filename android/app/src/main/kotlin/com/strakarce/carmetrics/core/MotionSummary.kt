package com.strakarce.carmetrics.core

import kotlin.math.abs

data class MotionSummary(
    val validSamples: Long,
    val rejectedSamples: Long,
    val maxAccelerationG: Double?,
    val maxBrakingG: Double?,
    val maxLateralG: Double?,
    val maxVerticalG: Double?,
    val maxTotalG: Double?,
    val accelerationEvents: Long,
    val brakingEvents: Long,
)

class MotionSummaryCalculator(
    private val orientation: Quaternion,
    private val maximumGravityAgeNs: Long = 100_000_000,
) {
    private var gravity: Vec3? = null
    private var gravityTimestamp: Long? = null
    private var lastAccelerationTimestamp: Long? = null
    private var valid = 0L
    private var rejected = 0L
    private var accelerationPeak: Double? = null
    private var brakingPeak: Double? = null
    private var lateralPeak: Double? = null
    private var verticalPeak: Double? = null
    private var totalPeak: Double? = null
    private var accelerationEvents = 0L
    private var brakingEvents = 0L
    private val detector = LongitudinalEventDetector()

    init {
        require(maximumGravityAgeNs > 0)
        orientation.normalized()
    }

    fun addGravity(elapsedNs: Long, value: Vec3?) {
        gravity = value?.takeIf { it.isFinite() && elapsedNs >= 0 }
        gravityTimestamp = if (gravity != null) elapsedNs else null
    }

    fun addAcceleration(elapsedNs: Long, value: Vec3?) {
        val previous = lastAccelerationTimestamp
        lastAccelerationTimestamp = elapsedNs
        val gravityValue = gravity
        val gravityTime = gravityTimestamp
        if (
            elapsedNs < 0 || (previous != null && elapsedNs <= previous) ||
            value == null || !value.isFinite() || gravityValue == null || gravityTime == null ||
            elapsedNs < gravityTime || elapsedNs - gravityTime > maximumGravityAgeNs
        ) {
            rejected++
            record(detector.flush())
            return
        }
        val processed = AccelerationProcessor.process(value, gravityValue, orientation)
        val longitudinal = processed.gForce.x
        accelerationPeak = maxOf(accelerationPeak ?: 0.0, longitudinal)
        brakingPeak = maxOf(brakingPeak ?: 0.0, -longitudinal)
        lateralPeak = maxOf(lateralPeak ?: 0.0, abs(processed.gForce.y))
        verticalPeak = maxOf(verticalPeak ?: 0.0, abs(processed.gForce.z))
        totalPeak = maxOf(totalPeak ?: 0.0, processed.totalG)
        valid++
        record(detector.add(elapsedNs, processed.linearVehicleMps2.x))
    }

    fun finish(): MotionSummary {
        record(detector.flush())
        return MotionSummary(
            valid, rejected, accelerationPeak, brakingPeak, lateralPeak, verticalPeak, totalPeak,
            accelerationEvents, brakingEvents,
        )
    }

    private fun record(event: DrivingEvent?) {
        when (event?.kind) {
            "acceleration" -> accelerationEvents++
            "braking" -> brakingEvents++
        }
    }
}

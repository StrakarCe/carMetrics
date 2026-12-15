package com.strakarce.carmetrics.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

const val STANDARD_GRAVITY = 9.80665

data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = Vec3(x * scale, y * scale, z * scale)

    fun magnitude(): Double = sqrt(x * x + y * y + z * z)

    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
    }
}

data class Quaternion(val w: Double, val x: Double, val y: Double, val z: Double) {
    fun normalized(): Quaternion {
        val norm = sqrt(w * w + x * x + y * y + z * z)
        require(norm.isFinite() && norm > 0.0) { "Quaternion must have a finite non-zero norm." }
        return Quaternion(w / norm, x / norm, y / norm, z / norm)
    }

    fun conjugate() = Quaternion(w, -x, -y, -z)

    operator fun times(other: Quaternion) = Quaternion(
        w * other.w - x * other.x - y * other.y - z * other.z,
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
    )

    fun rotate(vector: Vec3): Vec3 {
        require(vector.isFinite()) { "Vector components must be finite." }
        val unit = normalized()
        val pureVector = Quaternion(0.0, vector.x, vector.y, vector.z)
        val rotated = unit * pureVector * unit.conjugate()
        return Vec3(rotated.x, rotated.y, rotated.z)
    }

    companion object {
        val IDENTITY = Quaternion(1.0, 0.0, 0.0, 0.0)

        fun fromAxisAngle(axis: Vec3, angleRadians: Double): Quaternion {
            require(angleRadians.isFinite()) { "Angle must be finite." }
            val magnitude = axis.magnitude()
            require(magnitude.isFinite() && magnitude > 0.0) { "Rotation axis must be non-zero." }
            val halfAngle = angleRadians / 2.0
            val scale = sin(halfAngle) / magnitude
            return Quaternion(
                cos(halfAngle),
                axis.x * scale,
                axis.y * scale,
                axis.z * scale,
            ).normalized()
        }

        fun fromYawPitchRoll(yaw: Double, pitch: Double, roll: Double): Quaternion {
            require(yaw.isFinite() && pitch.isFinite() && roll.isFinite()) {
                "Angles must be finite."
            }
            val halfYaw = yaw / 2.0
            val halfPitch = pitch / 2.0
            val halfRoll = roll / 2.0
            val cy = cos(halfYaw)
            val sy = sin(halfYaw)
            val cp = cos(halfPitch)
            val sp = sin(halfPitch)
            val cr = cos(halfRoll)
            val sr = sin(halfRoll)
            return Quaternion(
                cr * cp * cy + sr * sp * sy,
                sr * cp * cy - cr * sp * sy,
                cr * sp * cy + sr * cp * sy,
                cr * cp * sy - sr * sp * cy,
            ).normalized()
        }
    }
}

data class StationarySample(
    val elapsedNs: Long,
    val acceleration: Vec3,
    val gravity: Vec3,
    val gyroscope: Vec3,
)

data class CalibrationLimits(
    val minimumSamples: Int = 100,
    val minimumDurationNs: Long = 1_000_000_000,
    val maximumAccelerationDeviation: Double = 0.25,
    val maximumGyroscopeDeviation: Double = 0.02,
    val maximumGyroscopeMean: Double = 0.1,
    val maximumAccelerationGravityDifference: Double = 1.0,
    val minimumGravityMagnitude: Double = 0.8 * STANDARD_GRAVITY,
    val maximumGravityMagnitude: Double = 1.2 * STANDARD_GRAVITY,
)

data class CalibrationResult(
    val accepted: Boolean,
    val reason: String?,
    val accelerationMean: Vec3?,
    val gravityMean: Vec3?,
    val gyroscopeBias: Vec3?,
    val accelerationDeviation: Double?,
    val gyroscopeDeviation: Double?,
    val quality: Double,
)

object CalibrationEngine {
    fun calibrate(
        samples: List<StationarySample>,
        limits: CalibrationLimits = CalibrationLimits(),
    ): CalibrationResult {
        require(limits.minimumSamples > 1)
        require(limits.minimumDurationNs > 0)
        require(limits.maximumAccelerationDeviation.isFinite() && limits.maximumAccelerationDeviation > 0.0)
        require(limits.maximumGyroscopeDeviation.isFinite() && limits.maximumGyroscopeDeviation > 0.0)
        require(limits.maximumGyroscopeMean.isFinite() && limits.maximumGyroscopeMean > 0.0)
        require(
            limits.maximumAccelerationGravityDifference.isFinite() &&
                limits.maximumAccelerationGravityDifference > 0.0,
        )
        require(
            limits.minimumGravityMagnitude.isFinite() &&
                limits.maximumGravityMagnitude.isFinite() &&
                limits.minimumGravityMagnitude > 0.0 &&
                limits.maximumGravityMagnitude > limits.minimumGravityMagnitude,
        )

        if (samples.size < limits.minimumSamples) {
            return rejected("Not enough stationary samples.")
        }
        if (samples.any {
                !it.acceleration.isFinite() || !it.gravity.isFinite() || !it.gyroscope.isFinite()
            }
        ) {
            return rejected("Calibration contains a non-finite sensor value.")
        }
        if (samples.zipWithNext().any { (first, second) -> second.elapsedNs <= first.elapsedNs }) {
            return rejected("Calibration timestamps must be strictly increasing.")
        }
        if (samples.last().elapsedNs - samples.first().elapsedNs < limits.minimumDurationNs) {
            return rejected("Stationary window is too short.")
        }

        val accelerationMean = mean(samples.map { it.acceleration })
        val gravityMean = mean(samples.map { it.gravity })
        val gyroscopeMean = mean(samples.map { it.gyroscope })
        val accelerationDeviation = deviation(samples.map { it.acceleration }, accelerationMean)
        val gyroscopeDeviation = deviation(samples.map { it.gyroscope }, gyroscopeMean)
        val worstRatio = max(
            accelerationDeviation / limits.maximumAccelerationDeviation,
            gyroscopeDeviation / limits.maximumGyroscopeDeviation,
        )
        val quality = (1.0 - worstRatio).coerceIn(0.0, 1.0)

        if (gravityMean.magnitude() !in limits.minimumGravityMagnitude..limits.maximumGravityMagnitude) {
            return rejected("Gravity magnitude is outside the acceptable range.")
        }
        if ((accelerationMean - gravityMean).magnitude() > limits.maximumAccelerationGravityDifference) {
            return rejected("Acceleration and gravity are inconsistent.")
        }
        if (gyroscopeMean.magnitude() > limits.maximumGyroscopeMean) {
            return rejected("The device is rotating during calibration.")
        }
        if (accelerationDeviation > limits.maximumAccelerationDeviation) {
            return CalibrationResult(
                false,
                "Acceleration is not stable enough.",
                accelerationMean,
                gravityMean,
                gyroscopeMean,
                accelerationDeviation,
                gyroscopeDeviation,
                quality,
            )
        }
        if (gyroscopeDeviation > limits.maximumGyroscopeDeviation) {
            return CalibrationResult(
                false,
                "Gyroscope is not stable enough.",
                accelerationMean,
                gravityMean,
                gyroscopeMean,
                accelerationDeviation,
                gyroscopeDeviation,
                quality,
            )
        }
        return CalibrationResult(
            true,
            null,
            accelerationMean,
            gravityMean,
            gyroscopeMean,
            accelerationDeviation,
            gyroscopeDeviation,
            quality,
        )
    }

    private fun rejected(reason: String) = CalibrationResult(
        accepted = false,
        reason = reason,
        accelerationMean = null,
        gravityMean = null,
        gyroscopeBias = null,
        accelerationDeviation = null,
        gyroscopeDeviation = null,
        quality = 0.0,
    )

    private fun mean(values: List<Vec3>): Vec3 =
        values.fold(Vec3.ZERO, Vec3::plus) * (1.0 / values.size)

    private fun deviation(values: List<Vec3>, average: Vec3): Double {
        val variance = values.fold(Vec3.ZERO) { sum, value ->
            val residual = value - average
            sum + Vec3(
                residual.x * residual.x,
                residual.y * residual.y,
                residual.z * residual.z,
            )
        } * (1.0 / values.size)
        return sqrt((variance.x + variance.y + variance.z) / 3.0)
    }
}

data class ProcessedAcceleration(
    val rawVehicleMps2: Vec3,
    val linearVehicleMps2: Vec3,
    val gForce: Vec3,
    val totalG: Double,
)

object AccelerationProcessor {
    fun process(
        accelerationPhoneMps2: Vec3,
        gravityPhoneMps2: Vec3,
        phoneToVehicle: Quaternion,
    ): ProcessedAcceleration {
        val rawVehicle = phoneToVehicle.rotate(accelerationPhoneMps2)
        val gravityVehicle = phoneToVehicle.rotate(gravityPhoneMps2)
        val linearVehicle = rawVehicle - gravityVehicle
        val gForce = linearVehicle * (1.0 / STANDARD_GRAVITY)
        return ProcessedAcceleration(
            rawVehicleMps2 = rawVehicle,
            linearVehicleMps2 = linearVehicle,
            gForce = gForce,
            totalG = gForce.magnitude(),
        )
    }
}

class LowPassFilter(
    private val timeConstantSeconds: Double,
    private val maximumGapNs: Long = 500_000_000,
) {
    private var lastTimestampNs: Long? = null
    private var filtered: Vec3? = null

    init {
        require(timeConstantSeconds.isFinite() && timeConstantSeconds > 0.0)
        require(maximumGapNs > 0)
    }

    fun add(value: Vec3, elapsedNs: Long): Vec3 {
        require(value.isFinite()) { "Filter input must be finite." }
        val previousTime = lastTimestampNs
        val previousValue = filtered
        if (
            previousTime == null ||
            previousValue == null ||
            elapsedNs <= previousTime ||
            elapsedNs - previousTime > maximumGapNs
        ) {
            filtered = value
            lastTimestampNs = elapsedNs
            return value
        }

        val deltaSeconds = (elapsedNs - previousTime) / 1_000_000_000.0
        val alpha = deltaSeconds / (timeConstantSeconds + deltaSeconds)
        val result = previousValue + (value - previousValue) * alpha
        filtered = result
        lastTimestampNs = elapsedNs
        return result
    }

    fun reset() {
        lastTimestampNs = null
        filtered = null
    }
}

data class DrivingEvent(
    val kind: String,
    val startElapsedNs: Long,
    val endElapsedNs: Long,
    val peakLongitudinalMps2: Double,
) {
    val durationNs: Long get() = endElapsedNs - startElapsedNs
}

class LongitudinalEventDetector(
    private val startThresholdMps2: Double = 0.25 * STANDARD_GRAVITY,
    private val stopThresholdMps2: Double = 0.15 * STANDARD_GRAVITY,
    private val minimumDurationNs: Long = 300_000_000,
    private val maximumGapNs: Long = 500_000_000,
) {
    private var activeKind: String? = null
    private var startElapsedNs = 0L
    private var lastActiveElapsedNs = 0L
    private var peak = 0.0

    init {
        require(startThresholdMps2 > stopThresholdMps2 && stopThresholdMps2 >= 0.0)
        require(minimumDurationNs >= 0)
        require(maximumGapNs > 0)
    }

    fun add(elapsedNs: Long, longitudinalMps2: Double): DrivingEvent? {
        require(elapsedNs >= 0 && longitudinalMps2.isFinite())
        val currentKind = kindAt(longitudinalMps2, startThresholdMps2)
        val active = activeKind
        if (active == null) {
            if (currentKind != null) begin(currentKind, elapsedNs, longitudinalMps2)
            return null
        }

        require(elapsedNs >= lastActiveElapsedNs) { "Event timestamps must not move backward." }
        if (elapsedNs - lastActiveElapsedNs > maximumGapNs) {
            val completed = finish(lastActiveElapsedNs)
            if (currentKind != null) begin(currentKind, elapsedNs, longitudinalMps2)
            return completed
        }
        val sameDirection = kindAt(longitudinalMps2, stopThresholdMps2) == active
        if (sameDirection) {
            lastActiveElapsedNs = elapsedNs
            if (abs(longitudinalMps2) > abs(peak)) peak = longitudinalMps2
            return null
        }

        val completed = finish(elapsedNs)
        if (currentKind != null) begin(currentKind, elapsedNs, longitudinalMps2)
        return completed
    }

    fun flush(): DrivingEvent? = finish(lastActiveElapsedNs)

    private fun begin(kind: String, elapsedNs: Long, value: Double) {
        activeKind = kind
        startElapsedNs = elapsedNs
        lastActiveElapsedNs = elapsedNs
        peak = value
    }

    private fun finish(endElapsedNs: Long): DrivingEvent? {
        val kind = activeKind ?: return null
        val event = if (endElapsedNs - startElapsedNs >= minimumDurationNs) {
            DrivingEvent(kind, startElapsedNs, endElapsedNs, peak)
        } else {
            null
        }
        activeKind = null
        startElapsedNs = 0
        lastActiveElapsedNs = 0
        peak = 0.0
        return event
    }

    private fun kindAt(value: Double, threshold: Double): String? = when {
        value > 0.0 && value >= threshold -> "acceleration"
        value < 0.0 && value <= -threshold -> "braking"
        else -> null
    }
}

fun estimateTiltRadians(gravityVehicle: Vec3): Pair<Double, Double> {
    require(gravityVehicle.isFinite() && gravityVehicle.magnitude() > 0.0)
    val roll = atan2(gravityVehicle.y, gravityVehicle.z)
    val pitch = atan2(
        -gravityVehicle.x,
        sqrt(gravityVehicle.y * gravityVehicle.y + gravityVehicle.z * gravityVehicle.z),
    )
    return roll to pitch
}

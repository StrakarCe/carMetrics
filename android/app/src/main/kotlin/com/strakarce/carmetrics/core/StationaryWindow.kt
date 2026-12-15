package com.strakarce.carmetrics.core

enum class CalibrationSensor { ACCELEROMETER, GRAVITY, GYROSCOPE }

class StationaryWindow(
    private val maximumAgeNs: Long = 100_000_000,
    private val maximumSamples: Int = 5000,
) {
    private data class TimedVector(val elapsedNs: Long, val value: Vec3)

    private var gravity: TimedVector? = null
    private var gyroscope: TimedVector? = null
    private var lastAccelerationNs: Long? = null
    private val samples = mutableListOf<StationarySample>()

    init {
        require(maximumAgeNs > 0 && maximumSamples > 1)
    }

    fun add(sensor: CalibrationSensor, elapsedNs: Long, value: Vec3) {
        require(elapsedNs >= 0 && value.isFinite()) { "Invalid calibration sensor sample." }
        when (sensor) {
            CalibrationSensor.GRAVITY -> {
                require(gravity == null || elapsedNs > gravity!!.elapsedNs) { "Gravity timestamps moved backward." }
                gravity = TimedVector(elapsedNs, value)
            }
            CalibrationSensor.GYROSCOPE -> {
                require(gyroscope == null || elapsedNs > gyroscope!!.elapsedNs) { "Gyroscope timestamps moved backward." }
                gyroscope = TimedVector(elapsedNs, value)
            }
            CalibrationSensor.ACCELEROMETER -> {
                require(lastAccelerationNs == null || elapsedNs > lastAccelerationNs!!) {
                    "Accelerometer timestamps moved backward."
                }
                lastAccelerationNs = elapsedNs
                val g = gravity ?: return
                val gyro = gyroscope ?: return
                if (elapsedNs < g.elapsedNs || elapsedNs < gyro.elapsedNs) return
                if (elapsedNs - g.elapsedNs > maximumAgeNs || elapsedNs - gyro.elapsedNs > maximumAgeNs) return
                require(samples.size < maximumSamples) { "Too many calibration samples." }
                samples.add(StationarySample(elapsedNs, value, g.value, gyro.value))
            }
        }
    }

    fun snapshot(): List<StationarySample> = samples.toList()
}

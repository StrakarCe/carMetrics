package com.strakarce.carmetrics

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import com.strakarce.carmetrics.core.CalibrationSensor
import com.strakarce.carmetrics.core.StationarySample
import com.strakarce.carmetrics.core.StationaryWindow
import com.strakarce.carmetrics.core.Vec3

data class CalibrationSensorKeys(
    val accelerometer: String,
    val gravity: String,
    val gyroscope: String,
)

class StationaryCalibrationCollector(
    private val manager: SensorManager,
    private val complete: (List<StationarySample>?, CalibrationSensorKeys?, String?) -> Unit,
) : SensorEventListener {
    private val handler = Handler(Looper.getMainLooper())
    private val window = StationaryWindow()
    private var closed = false
    private var sensorKeys: CalibrationSensorKeys? = null
    private val finish = Runnable {
        val samples = window.snapshot()
        close()
        complete(samples, sensorKeys, null)
    }

    fun start(): String? {
        val sensors = listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GRAVITY, Sensor.TYPE_GYROSCOPE)
            .map { manager.getDefaultSensor(it) ?: return "Accelerometer, gravity and gyroscope sensors are required." }
        sensorKeys = CalibrationSensorKeys(
            MainActivity.sensorKey(sensors[0]),
            MainActivity.sensorKey(sensors[1]),
            MainActivity.sensorKey(sensors[2]),
        )
        for (sensor in sensors) {
            if (!manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler)) {
                close()
                return "A required sensor could not be registered."
            }
        }
        handler.postDelayed(finish, WINDOW_MS)
        return null
    }

    fun close() {
        if (closed) return
        closed = true
        handler.removeCallbacks(finish)
        manager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (closed) return
        val type = when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> CalibrationSensor.ACCELEROMETER
            Sensor.TYPE_GRAVITY -> CalibrationSensor.GRAVITY
            Sensor.TYPE_GYROSCOPE -> CalibrationSensor.GYROSCOPE
            else -> return
        }
        if (event.values.size < 3) {
            close()
            complete(null, null, "A required sensor returned an incomplete vector.")
            return
        }
        try {
            window.add(
                type,
                event.timestamp,
                Vec3(event.values[0].toDouble(), event.values[1].toDouble(), event.values[2].toDouble()),
            )
        } catch (error: IllegalArgumentException) {
            close()
            complete(null, null, error.message ?: "Invalid calibration sensor data.")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val WINDOW_MS = 5_000L
    }
}

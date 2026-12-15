package com.strakarce.carmetrics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.strakarce.carmetrics.core.liveGpsSpeedMps
import com.strakarce.carmetrics.core.elapsedDurationMs
import io.flutter.plugin.common.EventChannel

object TripState {
    @Volatile
    var tripId: String? = null

    @Volatile
    var state: String = "idle"

    val isActive: Boolean
        get() = when (state) {
            "starting", "recording", "stopping" -> true
            else -> false
        }

    @Volatile
    var gpsState: String = "unavailable"

    @Volatile
    var batteryPercent: Int? = null

    @Volatile
    var storage: StorageStatus = StorageStatus(null, "Storage status has not been checked.")

    @Volatile
    var liveGpsFix: GpsSample? = null

    @Volatile
    var startedElapsedNs: Long? = null

    fun liveDurationMs(): Long? =
        if (state == "recording") elapsedDurationMs(startedElapsedNs, SystemClock.elapsedRealtimeNanos()) else null

    fun liveSpeedMps(): Double? {
        if (state != "recording" || gpsState != "receiving") return null
        val fix = liveGpsFix ?: return null
        return liveGpsSpeedMps(
            fix.speedMps?.toDouble(), fix.horizontalAccuracyM?.toDouble(),
            fix.elapsedNs, SystemClock.elapsedRealtimeNanos(),
        )
    }

    @Volatile
    var acceptedSamples: Long = 0

    @Volatile
    var savedSamples: Long = 0

    @Volatile
    var droppedSamples: Long = 0

    @Volatile
    var error: String? = null

    @Volatile
    var ratesHz: Map<String, Double> = emptyMap()

    @Volatile
    var sensorStates: Map<String, String> = emptyMap()

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var eventSink: EventChannel.EventSink? = null

    fun listen(sink: EventChannel.EventSink?) {
        eventSink = sink
        publish()
    }

    fun publish() {
        val currentStorage = storage
        val event = mapOf(
            "tripId" to tripId,
            "state" to state,
            "gpsState" to gpsState,
            "batteryPercent" to batteryPercent,
            "storageAvailableBytes" to currentStorage.availableBytes,
            "storageLow" to currentStorage.isLow,
            "storageError" to currentStorage.error,
            "liveSpeedMps" to liveSpeedMps(),
            "liveDurationMs" to liveDurationMs(),
            "acceptedSamples" to acceptedSamples,
            "savedSamples" to savedSamples,
            "droppedSamples" to droppedSamples,
            "error" to error,
            "ratesHz" to ratesHz,
            "sensorStates" to sensorStates,
        )
        mainHandler.post { eventSink?.success(event) }
    }

    fun updateRates(rates: Map<String, Double>) {
        ratesHz = rates
        publish()
    }

    fun setSensorState(key: String, state: String) {
        sensorStates = sensorStates + (key to state)
        publish()
    }

    fun reset(trip: String, startNs: Long) {
        tripId = trip
        startedElapsedNs = startNs
        state = "starting"
        gpsState = "waiting"
        liveGpsFix = null
        acceptedSamples = 0
        savedSamples = 0
        droppedSamples = 0
        error = null
        ratesHz = emptyMap()
        sensorStates = emptyMap()
        publish()
    }
}

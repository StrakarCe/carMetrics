package com.strakarce.carmetrics

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.database.sqlite.SQLiteException
import com.strakarce.carmetrics.core.IngestionGate
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class TripRecordingService : Service(), SensorEventListener, LocationListener {
    private val ingestion = IngestionGate()
    private val records = ArrayBlockingQueue<QueuedRecord>(20_000)
    private val rateWindows = ConcurrentHashMap<String, RateWindow>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var sensorThread: HandlerThread? = null
    private var sensorManager: SensorManager? = null
    private var locationManager: LocationManager? = null
    private var writerThread: Thread? = null
    @Volatile
    private var stopRequested = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeTripId: String? = null
    private var elapsedAnchorNs = 0L
    private var utcAnchorMs = 0L
    private var recordingStartedElapsedMs = 0L
    @Volatile
    private var lastGpsFixElapsedMs = 0L
    private var lastNotificationMs = 0L

    private val ratePublisher = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            TripState.batteryPercent = batteryPercent(applicationContext)
            TripState.storage = storageStatus(applicationContext)
            val lastFix = lastGpsFixElapsedMs
            val lastGpsActivity = if (lastFix == 0L) recordingStartedElapsedMs else lastFix
            if (
                TripState.gpsState != "disabled" &&
                TripState.gpsState != "permission_denied" &&
                now - lastGpsActivity > GPS_LOSS_TIMEOUT_MS
            ) {
                TripState.gpsState = if (lastFix == 0L) "unavailable" else "lost"
            }
            val rates = rateWindows.mapNotNull { (key, window) ->
                window.takeRate()?.let { key to it }
            }.toMap()
            TripState.updateRates(rates)
            updateNotificationIfDue()
            if (ingestion.isOpen) mainHandler.postDelayed(this, RATE_PUBLISH_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRecording(intent.getStringExtra(EXTRA_TRIP_ID))
            return START_NOT_STICKY
        }

        val requestedTripId = intent?.getStringExtra(EXTRA_TRIP_ID) ?: TripState.tripId
        val persistedTrip = if (requestedTripId == null) {
            TripDatabase(applicationContext).use { it.activeTrip() }
        } else {
            null
        }
        val tripId = requestedTripId ?: persistedTrip?.id
        if (tripId.isNullOrBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (persistedTrip != null) {
            TripState.tripId = persistedTrip.id
            TripState.acceptedSamples = persistedTrip.acceptedSamples
            TripState.savedSamples = persistedTrip.savedSamples
            TripState.droppedSamples = persistedTrip.droppedSamples
            TripState.error = persistedTrip.error
            TripState.state = "starting"
        }
        startRecording(tripId)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        ingestion.close()
        stopSensorAndLocationUpdates()
        mainHandler.removeCallbacks(ratePublisher)
        wakeLock?.let { lock ->
            if (lock.isHeld) lock.release()
        }
        wakeLock = null
        isRunning = false
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!ingestion.isOpen) return
        val sensorKey = MainActivity.sensorKey(event.sensor)
        rateWindows.computeIfAbsent(sensorKey) { RateWindow() }.add(event.timestamp)

        val elapsedNs = event.timestamp
        val record = QueuedRecord.Raw(
            RawSample(
                sensorKey = sensorKey,
                elapsedNs = elapsedNs,
                utcMs = utcFor(elapsedNs),
                accuracy = event.accuracy,
                values = event.values.copyOf(),
            ),
        )
        ingestion.runIfOpen {
            TripState.acceptedSamples += 1
            if (!records.offer(record)) {
                TripState.droppedSamples += 1
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onLocationChanged(location: Location) {
        if (!ingestion.isOpen) return
        val elapsedNs = location.elapsedRealtimeNanos
        val sample = GpsSample(
            elapsedNs = elapsedNs,
            utcMs = utcFor(elapsedNs),
            latitude = location.latitude,
            longitude = location.longitude,
            altitudeM = if (location.hasAltitude()) {
                location.altitude
            } else {
                null
            },
            speedMps = if (location.hasSpeed()) {
                location.speed
            } else {
                null
            },
            bearingDeg = if (location.hasBearing()) {
                location.bearing
            } else {
                null
            },
            horizontalAccuracyM = if (location.hasAccuracy()) {
                location.accuracy
            } else {
                null
            },
            verticalAccuracyM = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasVerticalAccuracy()
            ) {
                location.verticalAccuracyMeters
            } else {
                null
            },
            speedAccuracyMps = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasSpeedAccuracy()
            ) {
                location.speedAccuracyMetersPerSecond
            } else {
                null
            },
            bearingAccuracyDeg = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasBearingAccuracy()
            ) {
                location.bearingAccuracyDegrees
            } else {
                null
            },
            provider = location.provider ?: LocationManager.GPS_PROVIDER,
        )
        ingestion.runIfOpen {
            val lastFix = TripState.liveGpsFix
            if (lastFix == null || sample.elapsedNs >= lastFix.elapsedNs) {
                TripState.gpsState = "receiving"
                TripState.liveGpsFix = sample
                lastGpsFixElapsedMs = SystemClock.elapsedRealtime()
            }
            TripState.acceptedSamples += 1
            if (!records.offer(QueuedRecord.Gps(sample))) {
                TripState.droppedSamples += 1
            }
        }
    }

    override fun onProviderEnabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            TripState.gpsState = "waiting"
            TripState.publish()
        }
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            TripState.gpsState = "disabled"
            TripState.publish()
        }
    }

    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

    private fun startRecording(tripId: String) {
        if (ingestion.isOpen) return
        activeTripId = tripId
        startForegroundCompat()
        elapsedAnchorNs = SystemClock.elapsedRealtimeNanos()
        utcAnchorMs = System.currentTimeMillis()
        recordingStartedElapsedMs = SystemClock.elapsedRealtime()
        lastGpsFixElapsedMs = 0
        TripState.liveGpsFix = null
        acquireWakeLock()

        val thread = HandlerThread("roadtrack-sensors")
        thread.start()
        sensorThread = thread
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        val database = TripDatabase(applicationContext)
        val sensors = sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty()
        sensors.forEach { sensor ->
            val sensorKey = MainActivity.sensorKey(sensor)
            database.recordSensor(sensor, sensorKey)
            val periodUs = SensorRate.supportedPeriodUs(sensor)
            val registered = sensorManager?.registerListener(
                this,
                sensor,
                periodUs,
                0,
                Handler(thread.looper),
            ) ?: false
            TripState.setSensorState(
                sensorKey,
                if (registered) "registered" else "registration_failed",
            )
        }
        database.close()

        ingestion.open()
        TripState.tripId = tripId
        TripState.state = "recording"
        TripState.gpsState = "waiting"

        requestGpsUpdates(thread)

        val writer = Thread({ writeRecords(tripId) }, "roadtrack-sqlite-writer")
        writerThread = writer
        writer.start()
        mainHandler.removeCallbacks(ratePublisher)
        mainHandler.postDelayed(ratePublisher, RATE_PUBLISH_MS)
        publishNotification("Recording trip")
        TripState.publish()
    }

    private fun requestGpsUpdates(thread: HandlerThread) {
        val manager = locationManager ?: return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            TripState.gpsState = "permission_denied"
            return
        }
        try {
            if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                TripState.gpsState = "disabled"
            }
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                GPS_INTERVAL_MS,
                0f,
                this,
                thread.looper,
            )
        } catch (error: SecurityException) {
            TripState.gpsState = "permission_denied"
        } catch (error: IllegalArgumentException) {
            TripState.gpsState = "unavailable"
        }
    }

    private fun writeRecords(tripId: String) {
        val database = TripDatabase(applicationContext)
        var storageError: String? = null
        var inFlightCount = 0
        try {
            while (ingestion.isOpen || records.isNotEmpty()) {
                val batch = mutableListOf<QueuedRecord>()
                val next = records.poll(WRITER_WAIT_MS, TimeUnit.MILLISECONDS)
                if (next != null) {
                    batch.add(next)
                    records.drainTo(batch, MAX_BATCH_SIZE - 1)
                }
                if (batch.isEmpty()) continue

                inFlightCount = batch.size
                val raw = batch.mapNotNull { (it as? QueuedRecord.Raw)?.sample }
                val gps = batch.mapNotNull { (it as? QueuedRecord.Gps)?.sample }
                database.insertBatch(tripId, raw, gps)
                TripState.savedSamples += batch.size
                inFlightCount = 0
                database.updateCounters(
                    tripId,
                    TripState.acceptedSamples,
                    TripState.savedSamples,
                    TripState.droppedSamples,
                )
                updateNotificationIfDue()
                TripState.publish()
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            storageError = "The database writer was interrupted before the queue was flushed."
        } catch (error: SQLiteException) {
            storageError = error.message ?: "SQLite write failed."
        } finally {
            if (storageError != null) {
                ingestion.close()
                stopSensorAndLocationUpdates()
                TripState.droppedSamples += inFlightCount + records.size
                records.clear()
                TripState.error = storageError
                TripState.state = "error"
                publishFailureNotification("Recording failed: $storageError")
            }
            val finalState = when {
                storageError != null -> "error"
                stopRequested -> "completed"
                else -> "interrupted"
            }
            try {
                database.updateCounters(
                    tripId,
                    TripState.acceptedSamples,
                    TripState.savedSamples,
                    TripState.droppedSamples,
                    storageError,
                )
                database.finishTrip(
                    tripId,
                    finalState,
                    System.currentTimeMillis(),
                    SystemClock.elapsedRealtimeNanos(),
                    storageError,
                )
            } catch (error: SQLiteException) {
                TripState.error = error.message ?: "Could not finalize the trip in SQLite."
                TripState.state = "error"
                publishFailureNotification("Trip data could not be finalized: ${TripState.error}")
            }
            database.close()
            TripState.state = if (TripState.error == null) finalState else "error"
            TripState.publish()
            mainHandler.post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun stopRecording(requestedTripId: String?) {
        if (requestedTripId != null && requestedTripId != activeTripId) return
        stopRequested = true
        if (!ingestion.close()) return
        TripState.state = "stopping"
        stopSensorAndLocationUpdates()
        mainHandler.removeCallbacks(ratePublisher)
        TripState.publish()
        if (writerThread == null) {
            stopSelf()
        }
    }

    private fun stopSensorAndLocationUpdates() {
        sensorManager?.unregisterListener(this)
        try {
            locationManager?.removeUpdates(this)
        } catch (error: SecurityException) {
            TripState.gpsState = "permission_denied"
        }
        sensorThread?.quitSafely()
        sensorThread = null
    }

    private fun utcFor(elapsedNs: Long): Long =
        utcAnchorMs + (elapsedNs - elapsedAnchorNs) / NANOS_PER_MILLI

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ROADTRACK:trip-recording",
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun startForegroundCompat() {
        val notification = buildNotification("Preparing sensors")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL,
            "Trip recording",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Visible while ROADTRACK records a trip."
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    private fun buildNotification(text: String, ongoing: Boolean = true): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, NOTIFICATION_CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("ROADTRACK")
            .setContentText(text)
            .setOngoing(ongoing)
            .setContentIntent(pendingIntent)
        return builder.build()
    }

    private fun publishFailureNotification(text: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(FAILURE_NOTIFICATION_ID, buildNotification(text, ongoing = false))
    }

    private fun publishNotification(text: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    @Synchronized
    private fun updateNotificationIfDue() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotificationMs < NOTIFICATION_INTERVAL_MS) return
        lastNotificationMs = now
        val storage = TripState.storage
        val status = when {
            storage.error != null -> "Storage status unavailable"
            storage.isLow -> "Low storage"
            else -> "Recording"
        }
        publishNotification("$status · ${TripState.savedSamples} saved · ${TripState.droppedSamples} dropped")
    }

    private sealed interface QueuedRecord {
        data class Raw(val sample: RawSample) : QueuedRecord
        data class Gps(val sample: GpsSample) : QueuedRecord
    }

    private class RateWindow {
        private var firstNs = 0L
        private var lastNs = 0L
        private var count = 0

        @Synchronized
        fun add(timestampNs: Long) {
            if (count == 0) firstNs = timestampNs
            lastNs = timestampNs
            count += 1
        }

        @Synchronized
        fun takeRate(): Double? {
            val rate = if (count > 1 && lastNs > firstNs) {
                (count - 1) * NANOS_PER_SECOND.toDouble() / (lastNs - firstNs)
            } else {
                null
            }
            firstNs = 0
            lastNs = 0
            count = 0
            return rate
        }
    }

    companion object {
        const val ACTION_START = "com.strakarce.carmetrics.START_TRIP"
        const val ACTION_STOP = "com.strakarce.carmetrics.STOP_TRIP"
        const val EXTRA_TRIP_ID = "trip_id"

        private const val NOTIFICATION_CHANNEL = "roadtrack_recording"
        private const val NOTIFICATION_ID = 7402
        private const val FAILURE_NOTIFICATION_ID = 7403
        private const val RATE_PUBLISH_MS = 1_000L
        private const val GPS_INTERVAL_MS = 1_000L
        private const val GPS_LOSS_TIMEOUT_MS = 15_000L
        private const val WRITER_WAIT_MS = 500L
        private const val MAX_BATCH_SIZE = 256
        private const val NOTIFICATION_INTERVAL_MS = 5_000L
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000L

        @Volatile
        var isRunning: Boolean = false
    }
}

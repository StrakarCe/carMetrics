package com.strakarce.carmetrics

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.database.sqlite.SQLiteException
import com.strakarce.carmetrics.core.VehicleProfileInput
import com.strakarce.carmetrics.core.MountProfileInput
import com.strakarce.carmetrics.core.CalibrationEngine
import com.strakarce.carmetrics.core.TimelineCursor
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import java.io.IOException
import java.io.OutputStreamWriter
import java.util.concurrent.Executors

class MainActivity : FlutterActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var pendingPermissionResult: MethodChannel.Result? = null
    private var pendingExport: PendingExport? = null
    private var pendingCalibration: PendingCalibration? = null
    private val permissionRequestCode = 7401
    private val exportRequestCode = 7404

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            CONTROL_CHANNEL,
        ).setMethodCallHandler { call, result ->
            when (call.method) {
                "getCapabilities" -> result.success(getSensorCapabilities())
                "requestPermissions" -> requestRecordingPermissions(result)
                "getRecordingState" -> getRecordingState(result)
                "getTripHistory" -> getTripHistory(
                    call.argument<Any>("beforeStartedUtcMs"),
                    call.argument<Any>("beforeId"),
                    call.argument<Any>("search"),
                    result,
                )
                "deleteTrip" -> deleteTrip(call.argument<String>("tripId"), result)
                "getGnssSummary" -> getGnssSummary(call.argument<String>("tripId"), result)
                "getMotionSummary" -> getMotionSummary(call.argument<String>("tripId"), result)
                "getLeanSummary" -> getLeanSummary(call.argument<String>("tripId"), result)
                "getTripTimeline" -> getTripTimeline(
                    call.argument<String>("tripId"),
                    call.argument<Any>("afterElapsedNs"),
                    call.argument<Any>("afterSource"),
                    call.argument<Any>("afterId"),
                    result,
                )
                "getTripGpsTrack" -> getTripTimeline(
                    call.argument<String>("tripId"),
                    call.argument<Any>("afterElapsedNs"),
                    call.argument<Any>("afterSource"),
                    call.argument<Any>("afterId"),
                    result,
                    gpsOnly = true,
                )
                "exportGpx" -> requestExport(call.argument<String>("tripId"), ExportFormat.GPX, result)
                "exportCsv" -> requestExport(call.argument<String>("tripId"), ExportFormat.CSV, result)
                "exportJson" -> requestExport(call.argument<String>("tripId"), ExportFormat.JSON, result)
                "exportArchive" -> requestExport(call.argument<String>("tripId"), ExportFormat.ARCHIVE, result)
                "listVehicles" -> listVehicles(result)
                "saveVehicle" -> saveVehicle(
                    call.argument<String>("id"),
                    call.argument<String>("name"),
                    call.argument<String>("kind"),
                    result,
                )
                "deleteVehicle" -> deleteVehicle(call.argument<String>("id"), result)
                "listMounts" -> listMounts(call.argument<String>("vehicleId"), result)
                "saveMount" -> saveMount(
                    call.argument<String>("id"),
                    call.argument<String>("name"),
                    call.argument<String>("vehicleId"),
                    call.argument<Any>("quaternion"),
                    result,
                )
                "deleteMount" -> deleteMount(call.argument<String>("id"), result)
                "calibrateMount" -> calibrateMount(call.argument<String>("id"), result)
                "startTrip" -> startTrip(call.argument<String>("vehicleId"), call.argument<String>("mountId"), result)
                "stopTrip" -> stopTrip(call.argument<String>("tripId"), result)
                else -> result.notImplemented()
            }
        }

        EventChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            EVENTS_CHANNEL,
        ).setStreamHandler(
            object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    TripState.listen(events)
                }

                override fun onCancel(arguments: Any?) {
                    TripState.listen(null)
                }
            },
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequestCode) {
            pendingPermissionResult?.success(hasRecordingPermissions())
            pendingPermissionResult = null
        }
    }

    override fun onDestroy() {
        cancelCalibration("Calibration was interrupted because the activity closed.")
        pendingExport?.result?.error(
            "activity_destroyed",
            "The export was interrupted before a destination was selected.",
            null,
        )
        pendingExport = null
        TripState.listen(null)
        worker.shutdown()
        super.onDestroy()
    }

    override fun onPause() {
        if (pendingCalibration?.collectionComplete != true) {
            cancelCalibration("Calibration was interrupted because the app left the foreground.")
        }
        super.onPause()
    }

    @Deprecated("Android activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != exportRequestCode) return
        val pending = pendingExport ?: return
        pendingExport = null
        if (resultCode == Activity.RESULT_CANCELED) {
            pending.result.success(mapOf("cancelled" to true))
            return
        }
        val destination = data?.data
        if (resultCode != Activity.RESULT_OK || destination == null) {
            pending.result.error("export_destination_error", "No export destination was returned.", null)
            return
        }
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val openStream = {
                    val stream = contentResolver.openOutputStream(destination, "wt")
                        ?: throw IOException("The document provider did not open the selected file.")
                    stream.buffered()
                }
                val openWriter = { OutputStreamWriter(openStream(), Charsets.UTF_8) }
                val outcome: Map<String, Any> = when (pending.format) {
                    ExportFormat.GPX -> {
                        val exported = database.exportGpx(pending.tripId, openWriter)
                        mapOf(
                            "cancelled" to false,
                            "writtenPoints" to exported.writtenPoints,
                            "skippedPoints" to exported.skippedPoints,
                        )
                    }
                    ExportFormat.CSV -> mapOf(
                        "cancelled" to false,
                        "writtenRows" to database.exportCsv(pending.tripId, openWriter),
                    )
                    ExportFormat.JSON -> mapOf(
                        "cancelled" to false,
                        "writtenRows" to database.exportJson(pending.tripId, openWriter),
                    )
                    ExportFormat.ARCHIVE -> {
                        val exported = database.exportArchive(pending.tripId, openStream)
                        mapOf(
                            "cancelled" to false,
                            "writtenRows" to exported.writtenRows,
                            "writtenPoints" to exported.writtenPoints,
                            "skippedPoints" to exported.skippedPoints,
                        )
                    }
                }
                runOnUiThread { pending.result.success(outcome) }
            } catch (error: TripNotFoundException) {
                runOnUiThread {
                    pending.result.error("trip_not_found", "${error.message} The selected file was not written.", null)
                }
            } catch (error: TripStillRecordingException) {
                runOnUiThread {
                    pending.result.error("trip_active", "${error.message} The selected file was not written.", null)
                }
            } catch (error: SQLiteException) {
                runOnUiThread {
                    pending.result.error(
                        "database_error",
                        "Database export failed; the selected file may be incomplete: ${error.message}",
                        null,
                    )
                }
            } catch (error: IOException) {
                runOnUiThread {
                    pending.result.error(
                        "export_failed",
                        "Export failed; the selected file may be incomplete: ${error.message}",
                        null,
                    )
                }
            } catch (error: SecurityException) {
                runOnUiThread {
                    pending.result.error(
                        "export_denied",
                        "Export permission was denied; the selected file may be incomplete.",
                        null,
                    )
                }
            } catch (error: IllegalArgumentException) {
                runOnUiThread {
                    pending.result.error(
                        "export_failed",
                        "Export failed; the selected file may be incomplete: ${error.message}",
                        null,
                    )
                }
            } finally {
                database.close()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun requestExport(tripId: String?, format: ExportFormat, result: MethodChannel.Result) {
        if (tripId.isNullOrBlank()) {
            result.error("invalid_trip", "A trip identifier is required.", null)
            return
        }
        if (pendingExport != null) {
            result.error("export_in_progress", "Choose a destination for the current export first.", null)
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = format.mimeType
            putExtra(Intent.EXTRA_TITLE, "roadtrack-$tripId.${format.extension}")
        }
        pendingExport = PendingExport(tripId, format, result)
        try {
            startActivityForResult(intent, exportRequestCode)
        } catch (error: ActivityNotFoundException) {
            pendingExport = null
            result.error("document_picker_unavailable", "No document picker is available.", null)
        } catch (error: SecurityException) {
            pendingExport = null
            result.error("export_denied", error.message, null)
        }
    }

    private enum class ExportFormat(val mimeType: String, val extension: String) {
        GPX("application/gpx+xml", "gpx"),
        CSV("text/csv", "csv"),
        JSON("application/json", "json"),
        ARCHIVE("application/zip", "zip"),
    }

    private data class PendingExport(
        val tripId: String,
        val format: ExportFormat,
        val result: MethodChannel.Result,
    )

    private class PendingCalibration(val result: MethodChannel.Result) {
        var collector: StationaryCalibrationCollector? = null
        var collectionComplete = false
    }

    private fun cancelCalibration(message: String) {
        val pending = pendingCalibration ?: return
        pendingCalibration = null
        pending.collector?.close()
        pending.result.error("calibration_interrupted", message, null)
    }

    private fun getSensorCapabilities(): List<Map<String, Any>> {
        val manager = getSystemService(SENSOR_SERVICE) as SensorManager
        return manager.getSensorList(Sensor.TYPE_ALL).map { sensor ->
            val key = sensorKey(sensor)
            mapOf(
                "key" to key,
                "type" to sensor.type,
                "name" to sensor.name,
                "vendor" to sensor.vendor,
                "version" to sensor.version,
                "resolution" to sensor.resolution.toDouble(),
                "maxRange" to sensor.maximumRange.toDouble(),
                "powerMa" to sensor.power.toDouble(),
                "minDelayUs" to sensor.minDelay,
                "maxDelayUs" to sensor.maxDelay,
                "requestedHz" to SensorRate.requestedHz(sensor.type),
                "available" to true,
                "registrationState" to (TripState.sensorStates[key] ?: "not_started"),
            )
        }
    }

    private fun requestRecordingPermissions(result: MethodChannel.Result) {
        val missing = requiredPermissions().filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            result.success(true)
            return
        }
        if (pendingPermissionResult != null) {
            result.error("permission_request_in_progress", "A permission request is already active.", null)
            return
        }
        pendingPermissionResult = result
        requestPermissions(missing.toTypedArray(), permissionRequestCode)
    }

    private fun requiredPermissions(): List<String> {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return permissions
    }

    private fun hasRecordingPermissions(): Boolean =
        requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun getRecordingState(result: MethodChannel.Result) {
        worker.execute {
            synchronized(TripState) {
                val database = TripDatabase(applicationContext)
                try {
                    var trip = database.activeTrip()
                    if (
                        trip != null &&
                        !TripRecordingService.isRunning &&
                        !(trip.id == TripState.tripId && TripState.isActive)
                    ) {
                        database.markInterrupted(trip.id)
                        trip = trip.copy(state = "interrupted")
                    }
                    if (trip == null) trip = database.latestTrip()
                    val activeTrip = trip
                    runOnUiThread {
                        synchronized(TripState) {
                            val isLive = TripRecordingService.isRunning || TripState.isActive
                            TripState.batteryPercent = batteryPercent(applicationContext)
                            TripState.storage = storageStatus(applicationContext)
                            val storage = TripState.storage
                            if (activeTrip != null && !isLive) {
                                TripState.tripId = activeTrip.id
                                TripState.state = activeTrip.state
                                TripState.acceptedSamples = activeTrip.acceptedSamples
                                TripState.savedSamples = activeTrip.savedSamples
                                TripState.droppedSamples = activeTrip.droppedSamples
                                TripState.error = activeTrip.error
                            }
                            result.success(
                                mapOf(
                                    "tripId" to if (isLive) TripState.tripId else activeTrip?.id,
                                    "state" to if (isLive) TripState.state else activeTrip?.state ?: "idle",
                                    "gpsState" to TripState.gpsState,
                                    "batteryPercent" to TripState.batteryPercent,
                                    "storageAvailableBytes" to storage.availableBytes,
                                    "storageLow" to storage.isLow,
                                    "storageError" to storage.error,
                                    "liveSpeedMps" to if (isLive) TripState.liveSpeedMps() else null,
                                    "liveDurationMs" to if (isLive) TripState.liveDurationMs() else null,
                                    "acceptedSamples" to TripState.acceptedSamples,
                                    "savedSamples" to TripState.savedSamples,
                                    "droppedSamples" to TripState.droppedSamples,
                                    "ratesHz" to TripState.ratesHz,
                                    "sensorStates" to TripState.sensorStates,
                                    "error" to if (isLive) TripState.error else activeTrip?.error ?: TripState.error,
                                ),
                            )
                        }
                    }
                } catch (error: SQLiteException) {
                    runOnUiThread {
                        result.error("database_error", error.message, null)
                    }
                } finally {
                    database.close()
                }
            }
        }
    }

    private fun startTrip(vehicleId: String?, mountId: String?, result: MethodChannel.Result) {
        if (pendingCalibration != null) {
            result.error("calibration_in_progress", "Wait for calibration to finish before recording.", null)
            return
        }
        if (vehicleId != null && vehicleId.isBlank()) {
            result.error("invalid_vehicle", "Vehicle identifier must not be blank.", null)
            return
        }
        if (mountId != null && (mountId.isBlank() || vehicleId == null)) {
            result.error("invalid_mount", "A mount requires a selected vehicle.", null)
            return
        }
        if (!hasRecordingPermissions()) {
            result.error("permission_denied", "Grant location and notification permissions before recording.", null)
            return
        }
        if (TripRecordingService.isRunning) {
            result.error("trip_already_active", "A trip is already being recorded.", null)
            return
        }
        worker.execute {
            synchronized(TripState) {
                if (TripRecordingService.isRunning || TripState.isActive) {
                    runOnUiThread {
                        result.error("trip_already_active", "A trip is already being recorded.", null)
                    }
                    return@synchronized
                }
                val database = TripDatabase(applicationContext)
                try {
                    var previousTrip = database.activeTrip()
                    while (previousTrip != null) {
                        database.markInterrupted(previousTrip.id)
                        previousTrip = database.activeTrip()
                    }
                    val elapsedNs = SystemClock.elapsedRealtimeNanos()
                    val tripId = database.createTrip(System.currentTimeMillis(), elapsedNs, vehicleId, mountId)
                    TripState.reset(tripId, elapsedNs)
                    val intent = Intent(applicationContext, TripRecordingService::class.java).apply {
                        action = TripRecordingService.ACTION_START
                        putExtra(TripRecordingService.EXTRA_TRIP_ID, tripId)
                    }
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(intent)
                        } else {
                            startService(intent)
                        }
                        runOnUiThread { result.success(tripId) }
                    } catch (error: SecurityException) {
                        TripState.state = "error"
                        TripState.error = error.message ?: "The recording service could not be started."
                        TripState.publish()
                        database.finishTrip(
                            tripId,
                            "error",
                            System.currentTimeMillis(),
                            SystemClock.elapsedRealtimeNanos(),
                            TripState.error,
                        )
                        runOnUiThread {
                            result.error("service_start_denied", error.message, null)
                        }
                    } catch (error: IllegalStateException) {
                        TripState.state = "error"
                        TripState.error = error.message ?: "The recording service could not be started."
                        TripState.publish()
                        database.finishTrip(
                            tripId,
                            "error",
                            System.currentTimeMillis(),
                            SystemClock.elapsedRealtimeNanos(),
                            TripState.error,
                        )
                        runOnUiThread {
                            result.error("service_start_denied", error.message, null)
                        }
                    }
                } catch (error: SQLiteException) {
                    runOnUiThread {
                        result.error("database_error", error.message, null)
                    }
                } catch (error: IllegalArgumentException) {
                    runOnUiThread {
                        result.error("invalid_vehicle", error.message, null)
                    }
                } finally {
                    database.close()
                }
            }
        }
    }

    private fun getTripHistory(
        beforeStartedUtcMs: Any?,
        beforeId: Any?,
        search: Any?,
        result: MethodChannel.Result,
    ) {
        if (
            (beforeStartedUtcMs == null) != (beforeId == null) ||
            (beforeStartedUtcMs != null && beforeStartedUtcMs !is Int && beforeStartedUtcMs !is Long) ||
            (beforeId != null && (beforeId !is String || beforeId.isBlank()))
        ) {
            result.error("invalid_cursor", "Both valid history cursor fields are required.", null)
            return
        }
        if (search != null && (search !is String || search.length > 128)) {
            result.error("invalid_search", "Search must be a string of at most 128 characters.", null)
            return
        }
        val timestamp = (beforeStartedUtcMs as? Number)?.toLong()
        val id = beforeId
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val rows = database.tripHistory(timestamp, id, search as String?, HISTORY_PAGE_SIZE + 1)
                val entries = rows.take(HISTORY_PAGE_SIZE).map { trip ->
                    mapOf(
                        "id" to trip.id,
                        "state" to trip.state,
                        "startedUtcMs" to trip.startedUtcMs,
                        "durationMs" to trip.durationMs,
                        "acceptedSamples" to trip.acceptedSamples,
                        "savedSamples" to trip.savedSamples,
                        "droppedSamples" to trip.droppedSamples,
                        "error" to trip.error,
                        "vehicleName" to trip.vehicleName,
                        "vehicleKind" to trip.vehicleKind,
                    )
                }
                runOnUiThread {
                    result.success(mapOf("trips" to entries, "hasMore" to (rows.size > HISTORY_PAGE_SIZE)))
                }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun deleteTrip(tripId: String?, result: MethodChannel.Result) {
        if (tripId.isNullOrBlank()) {
            result.error("invalid_trip", "A trip identifier is required.", null)
            return
        }
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                database.deleteTrip(tripId)
                runOnUiThread { result.success(null) }
            } catch (error: TripNotFoundException) {
                runOnUiThread { result.error("trip_not_found", error.message, null) }
            } catch (error: TripDeleteRecordingException) {
                runOnUiThread { result.error("trip_active", error.message, null) }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun getGnssSummary(tripId: String?, result: MethodChannel.Result) {
        if (tripId.isNullOrBlank()) {
            result.error("invalid_trip", "A trip identifier is required.", null)
            return
        }
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val summary = database.gnssSummary(tripId)
                runOnUiThread {
                    if (summary == null) {
                        result.error("trip_not_found", "The requested trip does not exist.", null)
                    } else {
                        result.success(
                            mapOf(
                                "distanceM" to summary.distanceM,
                                "coveredDurationMs" to summary.coveredDurationMs,
                                "maxProviderSpeedMps" to summary.maxProviderSpeedMps,
                                "meanCoveredSpeedMps" to summary.meanCoveredSpeedMps,
                                "stoppedDurationMs" to summary.stoppedDurationMs,
                                "speedCoveredDurationMs" to summary.speedCoveredDurationMs,
                                "ascentM" to summary.ascentM,
                                "descentM" to summary.descentM,
                                "altitudeCoveredDurationMs" to summary.altitudeCoveredDurationMs,
                                "validFixes" to summary.validFixes,
                                "rejectedFixes" to summary.rejectedFixes,
                                "gaps" to summary.gaps,
                            ),
                        )
                    }
                }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun getLeanSummary(tripId: String?, result: MethodChannel.Result) {
        if (tripId.isNullOrBlank()) {
            result.error("invalid_trip", "A trip identifier is required.", null)
            return
        }
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val summary = database.leanSummary(tripId)
                val measurements = summary.measurements
                runOnUiThread {
                    result.success(
                        mapOf(
                            "reason" to summary.reason,
                            "accelerometerKey" to summary.sensorKeys?.accelerometer,
                            "gravityKey" to summary.sensorKeys?.gravity,
                            "gyroscopeKey" to summary.sensorKeys?.gyroscope,
                            "maxAbsoluteDegrees" to measurements?.maxAbsoluteDegrees,
                            "peakQuality" to measurements?.peakQuality,
                            "validSamples" to measurements?.validSamples,
                            "rejectedSamples" to measurements?.rejectedSamples,
                            "gaps" to measurements?.gaps,
                        ),
                    )
                }
            } catch (error: TripNotFoundException) {
                runOnUiThread { result.error("trip_not_found", error.message, null) }
            } catch (error: TripStillRecordingException) {
                runOnUiThread { result.error("trip_active", error.message, null) }
            } catch (error: IllegalArgumentException) {
                runOnUiThread { result.error("lean_invalid", error.message, null) }
            } catch (error: IOException) {
                runOnUiThread { result.error("lean_unavailable", error.message, null) }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun getTripTimeline(
        tripId: String?,
        afterElapsedNs: Any?,
        afterSource: Any?,
        afterId: Any?,
        result: MethodChannel.Result,
        gpsOnly: Boolean = false,
    ) {
        if (tripId.isNullOrBlank()) {
            result.error("invalid_trip", "A trip identifier is required.", null)
            return
        }
        val fields = listOf(afterElapsedNs, afterSource, afterId)
        val hasCursor = fields.any { it != null }
        if (hasCursor && fields.any { it !is Int && it !is Long }) {
            result.error("invalid_cursor", "All timeline cursor fields must be integers.", null)
            return
        }
        val cursor = if (hasCursor) {
            val elapsed = (afterElapsedNs as Number).toLong()
            val source = (afterSource as Number).toLong()
            val id = (afterId as Number).toLong()
            if (elapsed < 0 || source !in 0L..1L || id <= 0 || (gpsOnly && source != 1L)) {
                result.error("invalid_cursor", "The timeline cursor is invalid.", null)
                return
            }
            TimelineCursor(elapsed, source.toInt(), id)
        } else null
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val timeline = database.timelinePage(tripId, cursor, if (gpsOnly) 100 else 50, gpsOnly)
                val rows = timeline.page.rows.map { row ->
                    mapOf(
                        "elapsedNs" to row.cursor.elapsedNs,
                        "offsetNs" to row.cursor.elapsedNs - timeline.startedElapsedNs,
                        "source" to row.cursor.source,
                        "id" to row.cursor.id,
                        "sensorKey" to row.sensorKey,
                        "sensorType" to row.sensorType,
                        "x" to row.x, "y" to row.y, "z" to row.z,
                        "latitude" to row.latitude, "longitude" to row.longitude,
                        "speedMps" to row.speedMps, "accuracy" to row.accuracy,
                    )
                }
                runOnUiThread { result.success(mapOf("rows" to rows, "hasMore" to timeline.page.hasMore)) }
            } catch (error: TripNotFoundException) {
                runOnUiThread { result.error("trip_not_found", error.message, null) }
            } catch (error: TripStillRecordingException) {
                runOnUiThread { result.error("trip_active", error.message, null) }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun getMotionSummary(tripId: String?, result: MethodChannel.Result) {
        if (tripId.isNullOrBlank()) {
            result.error("invalid_trip", "A trip identifier is required.", null)
            return
        }
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val summary = database.motionSummary(tripId)
                val motion = summary.measurements
                runOnUiThread {
                    result.success(
                        mapOf(
                            "reason" to summary.reason,
                            "accelerometerKey" to summary.accelerometerKey,
                            "gravityKey" to summary.gravityKey,
                            "hasCalibration" to summary.hasCalibration,
                            "validSamples" to motion?.validSamples,
                            "rejectedSamples" to motion?.rejectedSamples,
                            "maxAccelerationG" to motion?.maxAccelerationG,
                            "maxBrakingG" to motion?.maxBrakingG,
                            "maxLateralG" to motion?.maxLateralG,
                            "maxVerticalG" to motion?.maxVerticalG,
                            "maxTotalG" to motion?.maxTotalG,
                            "accelerationEvents" to motion?.accelerationEvents,
                            "brakingEvents" to motion?.brakingEvents,
                        ),
                    )
                }
            } catch (error: TripNotFoundException) {
                runOnUiThread { result.error("trip_not_found", error.message, null) }
            } catch (error: TripStillRecordingException) {
                runOnUiThread { result.error("trip_active", error.message, null) }
            } catch (error: IllegalArgumentException) {
                runOnUiThread { result.error("motion_invalid", error.message, null) }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun listVehicles(result: MethodChannel.Result) {
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val vehicles = database.vehicleProfiles().map { vehicle ->
                    mapOf(
                        "id" to vehicle.id,
                        "name" to vehicle.name,
                        "kind" to vehicle.kind,
                        "createdUtcMs" to vehicle.createdUtcMs,
                    )
                }
                runOnUiThread { result.success(vehicles) }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun saveVehicle(
        id: String?,
        name: String?,
        kind: String?,
        result: MethodChannel.Result,
    ) {
        if (id != null && id.isBlank()) {
            result.error("invalid_vehicle", "Vehicle identifier must not be blank.", null)
            return
        }
        val input = try {
            VehicleProfileInput.validated(name, kind)
        } catch (error: IllegalArgumentException) {
            result.error("invalid_vehicle", error.message, null)
            return
        }
        worker.execute {
            synchronized(TripState) {
                val database = TripDatabase(applicationContext)
                try {
                    val vehicleId = if (id == null) {
                        database.createVehicle(input, System.currentTimeMillis()).id
                    } else {
                        if (!database.updateVehicle(id, input)) {
                            runOnUiThread {
                                result.error("vehicle_not_found", "Vehicle profile not found.", null)
                            }
                            return@synchronized
                        }
                        id
                    }
                    runOnUiThread { result.success(vehicleId) }
                } catch (error: VehicleLimitException) {
                    runOnUiThread { result.error("vehicle_limit", error.message, null) }
                } catch (error: SQLiteException) {
                    runOnUiThread { result.error("database_error", error.message, null) }
                } finally {
                    database.close()
                }
            }
        }
    }

    private fun deleteVehicle(id: String?, result: MethodChannel.Result) {
        if (id.isNullOrBlank()) {
            result.error("invalid_vehicle", "Vehicle identifier is required.", null)
            return
        }
        worker.execute {
            synchronized(TripState) {
                val database = TripDatabase(applicationContext)
                try {
                    val deleted = database.deleteVehicle(id)
                    runOnUiThread {
                        if (deleted) {
                            result.success(null)
                        } else {
                            result.error("vehicle_not_found", "Vehicle profile not found.", null)
                        }
                    }
                } catch (error: VehicleInUseException) {
                    runOnUiThread { result.error("vehicle_in_use", error.message, null) }
                } catch (error: SQLiteException) {
                    runOnUiThread { result.error("database_error", error.message, null) }
                } finally {
                    database.close()
                }
            }
        }
    }

    private fun listMounts(vehicleId: String?, result: MethodChannel.Result) {
        if (vehicleId.isNullOrBlank()) {
            result.error("invalid_vehicle", "Vehicle identifier is required.", null)
            return
        }
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val mounts = database.mountProfiles(vehicleId).map { mount ->
                    val calibration = database.latestCalibration(mount)
                    mapOf(
                        "id" to mount.id,
                        "vehicleId" to mount.vehicleId,
                        "name" to mount.name,
                        "quaternion" to listOf(
                            mount.phoneToVehicle.w, mount.phoneToVehicle.x,
                            mount.phoneToVehicle.y, mount.phoneToVehicle.z,
                        ),
                        "createdUtcMs" to mount.createdUtcMs,
                        "calibrationQuality" to calibration?.quality,
                        "calibrationSampleCount" to calibration?.sampleCount,
                        "calibrationCreatedUtcMs" to calibration?.createdUtcMs,
                    )
                }
                runOnUiThread { result.success(mounts) }
            } catch (error: SQLiteException) {
                runOnUiThread { result.error("database_error", error.message, null) }
            } finally {
                database.close()
            }
        }
    }

    private fun saveMount(
        id: String?,
        name: String?,
        vehicleId: String?,
        rawQuaternion: Any?,
        result: MethodChannel.Result,
    ) {
        if (id != null && id.isBlank()) {
            result.error("invalid_mount", "Mount identifier must not be blank.", null)
            return
        }
        val quaternion = (rawQuaternion as? List<*>)?.let { values ->
            if (values.all { it is Number }) values.map { (it as Number).toDouble() } else null
        }
        val input = try {
            MountProfileInput.validated(name, vehicleId, quaternion)
        } catch (error: IllegalArgumentException) {
            result.error("invalid_mount", error.message, null)
            return
        }
        worker.execute {
            synchronized(TripState) {
                val database = TripDatabase(applicationContext)
                try {
                    val savedId = database.saveMount(id, input, System.currentTimeMillis())
                    runOnUiThread { result.success(savedId) }
                } catch (error: MountLimitException) {
                    runOnUiThread { result.error("mount_limit", error.message, null) }
                } catch (error: MountInUseException) {
                    runOnUiThread { result.error("mount_in_use", error.message, null) }
                } catch (error: IllegalArgumentException) {
                    runOnUiThread { result.error("invalid_mount", error.message, null) }
                } catch (error: SQLiteException) {
                    runOnUiThread { result.error("database_error", error.message, null) }
                } finally {
                    database.close()
                }
            }
        }
    }

    private fun deleteMount(id: String?, result: MethodChannel.Result) {
        if (id.isNullOrBlank()) {
            result.error("invalid_mount", "Mount identifier is required.", null)
            return
        }
        worker.execute {
            synchronized(TripState) {
                val database = TripDatabase(applicationContext)
                try {
                    val deleted = database.deleteMount(id)
                    runOnUiThread {
                        if (deleted) result.success(null)
                        else result.error("mount_not_found", "Mount profile not found.", null)
                    }
                } catch (error: MountInUseException) {
                    runOnUiThread { result.error("mount_in_use", error.message, null) }
                } catch (error: SQLiteException) {
                    runOnUiThread { result.error("database_error", error.message, null) }
                } finally {
                    database.close()
                }
            }
        }
    }

    private fun calibrateMount(id: String?, result: MethodChannel.Result) {
        if (id.isNullOrBlank()) {
            result.error("invalid_mount", "Mount identifier is required.", null)
            return
        }
        if (pendingCalibration != null) {
            result.error("calibration_in_progress", "Calibration is already in progress.", null)
            return
        }
        if (TripRecordingService.isRunning || TripState.isActive) {
            result.error("trip_already_active", "Stop recording before calibration.", null)
            return
        }
        val pending = PendingCalibration(result)
        pendingCalibration = pending
        worker.execute {
            val database = TripDatabase(applicationContext)
            try {
                val mount = database.mountById(id)
                runOnUiThread {
                    if (pendingCalibration !== pending) return@runOnUiThread
                    if (mount == null) {
                        pendingCalibration = null
                        pending.result.error("mount_not_found", "Mount profile not found.", null)
                        return@runOnUiThread
                    }
                    if (TripRecordingService.isRunning || TripState.isActive) {
                        pendingCalibration = null
                        pending.result.error("trip_already_active", "Stop recording before calibration.", null)
                        return@runOnUiThread
                    }
                    val manager = getSystemService(SENSOR_SERVICE) as SensorManager
                    val collector = StationaryCalibrationCollector(manager) { samples, sensorKeys, error ->
                        if (pendingCalibration !== pending) return@StationaryCalibrationCollector
                        pending.collector = null
                        if (samples == null || sensorKeys == null) {
                            pendingCalibration = null
                            pending.result.error("calibration_failed", error ?: "Calibration sensor identities are unavailable.", null)
                        } else {
                            pending.collectionComplete = true
                            finishCalibration(pending, mount, samples, sensorKeys)
                        }
                    }
                    pending.collector = collector
                    try {
                        val error = collector.start()
                        if (error != null) {
                            collector.close()
                            pendingCalibration = null
                            pending.result.error("calibration_unavailable", error, null)
                        }
                    } catch (error: SecurityException) {
                        collector.close()
                        pendingCalibration = null
                        pending.result.error("calibration_denied", error.message, null)
                    }
                }
            } catch (error: SQLiteException) {
                runOnUiThread {
                    if (pendingCalibration === pending) {
                        pendingCalibration = null
                        pending.result.error("database_error", error.message, null)
                    }
                }
            } finally {
                database.close()
            }
        }
    }

    private fun finishCalibration(
        pending: PendingCalibration,
        mount: MountProfile,
        samples: List<com.strakarce.carmetrics.core.StationarySample>,
        sensorKeys: CalibrationSensorKeys,
    ) {
        worker.execute {
            val result = CalibrationEngine.calibrate(samples)
            if (!result.accepted) {
                runOnUiThread {
                    if (pendingCalibration === pending) {
                        pendingCalibration = null
                        pending.result.success(
                            mapOf(
                                "accepted" to false, "reason" to result.reason,
                                "sampleCount" to samples.size, "quality" to result.quality,
                                "accelerationDeviation" to result.accelerationDeviation,
                                "gyroscopeDeviation" to result.gyroscopeDeviation,
                            ),
                        )
                    }
                }
                return@execute
            }
            val database = TripDatabase(applicationContext)
            try {
                val saved = database.saveCalibration(
                    mount, result, samples.size, samples.last().elapsedNs - samples.first().elapsedNs,
                    System.currentTimeMillis(), sensorKeys,
                )
                runOnUiThread {
                    if (pendingCalibration === pending) {
                        pendingCalibration = null
                        pending.result.success(
                            mapOf(
                                "accepted" to true, "sampleCount" to saved.sampleCount,
                                "quality" to saved.quality,
                                "accelerationDeviation" to result.accelerationDeviation,
                                "gyroscopeDeviation" to result.gyroscopeDeviation,
                            ),
                        )
                    }
                }
            } catch (error: CalibrationStaleException) {
                runOnUiThread { failCalibration(pending, "calibration_stale", error.message) }
            } catch (error: MountInUseException) {
                runOnUiThread { failCalibration(pending, "mount_in_use", error.message) }
            } catch (error: SQLiteException) {
                runOnUiThread { failCalibration(pending, "database_error", error.message) }
            } finally {
                database.close()
            }
        }
    }

    private fun failCalibration(pending: PendingCalibration, code: String, message: String?) {
        if (pendingCalibration === pending) {
            pendingCalibration = null
            pending.result.error(code, message, null)
        }
    }

    private fun stopTrip(tripId: String?, result: MethodChannel.Result) {
        if (tripId.isNullOrBlank() || tripId != TripState.tripId || !TripRecordingService.isRunning) {
            result.error("trip_not_active", "The requested trip is not currently recording.", null)
            return
        }
        val intent = Intent(applicationContext, TripRecordingService::class.java).apply {
            action = TripRecordingService.ACTION_STOP
            putExtra(TripRecordingService.EXTRA_TRIP_ID, tripId)
        }
        startService(intent)
        result.success(null)
    }

    companion object {
        private const val CONTROL_CHANNEL = "roadtrack/control/v1"
        private const val EVENTS_CHANNEL = "roadtrack/events/v1"
        private const val HISTORY_PAGE_SIZE = 30

        fun sensorKey(sensor: Sensor): String =
            "${sensor.type}|${sensor.vendor}|${sensor.name}|${sensor.version}|${sensor.id}"
    }
}

internal object SensorRate {
    fun requestedHz(type: Int): Double = when (type) {
        Sensor.TYPE_ACCELEROMETER,
        Sensor.TYPE_GYROSCOPE -> 100.0
        Sensor.TYPE_GRAVITY,
        Sensor.TYPE_ROTATION_VECTOR -> 50.0
        Sensor.TYPE_MAGNETIC_FIELD -> 25.0
        else -> 1.0
    }

    fun requestedPeriodUs(type: Int): Int =
        (1_000_000.0 / requestedHz(type)).toInt()

    fun supportedPeriodUs(sensor: Sensor): Int {
        var period = requestedPeriodUs(sensor.type)
        if (sensor.minDelay > 0) period = maxOf(period, sensor.minDelay)
        if (sensor.maxDelay > 0) period = minOf(period, sensor.maxDelay)
        return period.coerceAtLeast(1)
    }
}

package com.strakarce.carmetrics

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.hardware.Sensor
import android.hardware.SensorManager
import com.strakarce.carmetrics.core.GnssFix
import com.strakarce.carmetrics.core.GnssStatistics
import com.strakarce.carmetrics.core.GnssSummary
import com.strakarce.carmetrics.core.GpxExportResult
import com.strakarce.carmetrics.core.GpxPoint
import com.strakarce.carmetrics.core.GpxWriter
import com.strakarce.carmetrics.core.CsvWriter
import com.strakarce.carmetrics.core.ExportRecords
import com.strakarce.carmetrics.core.JsonExportWriter
import com.strakarce.carmetrics.core.ArchiveExportResult
import com.strakarce.carmetrics.core.ArchiveWriter
import com.strakarce.carmetrics.core.RawValuesCodec
import com.strakarce.carmetrics.core.VehicleProfileInput
import com.strakarce.carmetrics.core.MountProfileInput
import com.strakarce.carmetrics.core.Quaternion
import com.strakarce.carmetrics.core.CalibrationResult
import com.strakarce.carmetrics.core.MotionSummary
import com.strakarce.carmetrics.core.MotionSummaryCalculator
import com.strakarce.carmetrics.core.Vec3
import com.strakarce.carmetrics.core.TimelineCursor
import com.strakarce.carmetrics.core.TimelinePage
import com.strakarce.carmetrics.core.TimelinePages
import com.strakarce.carmetrics.core.TimelineRecord
import com.strakarce.carmetrics.core.LeanSummary
import com.strakarce.carmetrics.core.LeanSummaryCalculator
import java.util.UUID
import java.io.Writer
import java.io.OutputStream
import java.io.IOException

data class TripRow(
    val id: String,
    val state: String,
    val acceptedSamples: Long,
    val savedSamples: Long,
    val droppedSamples: Long,
    val error: String?,
)

data class TripHistoryRow(
    val id: String,
    val state: String,
    val startedUtcMs: Long,
    val durationMs: Long?,
    val acceptedSamples: Long,
    val savedSamples: Long,
    val droppedSamples: Long,
    val error: String?,
    val vehicleName: String?,
    val vehicleKind: String?,
)

data class VehicleProfile(
    val id: String,
    val name: String,
    val kind: String,
    val createdUtcMs: Long,
)

data class MountProfile(
    val id: String,
    val name: String,
    val vehicleId: String,
    val phoneToVehicle: Quaternion,
    val createdUtcMs: Long,
    val revision: Long,
)

data class SavedCalibration(
    val id: String,
    val createdUtcMs: Long,
    val sampleCount: Int,
    val quality: Double,
)

data class TripMotionSummary(
    val reason: String?,
    val accelerometerKey: String?,
    val gravityKey: String?,
    val hasCalibration: Boolean,
    val measurements: MotionSummary?,
)

data class TripTimelinePage(val startedElapsedNs: Long, val page: TimelinePage)

data class TripLeanSummary(
    val reason: String?,
    val sensorKeys: CalibrationSensorKeys?,
    val measurements: LeanSummary?,
)

class VehicleLimitException : IllegalStateException("At most 100 vehicle profiles are supported.")
class VehicleInUseException : IllegalStateException("A recording is using this vehicle.")
class MountLimitException : IllegalStateException("At most 100 mount profiles are supported.")
class MountInUseException : IllegalStateException("A recording is using this mount.")
class CalibrationStaleException : IllegalStateException("The mount changed during calibration; retry.")
class TripNotFoundException : IllegalStateException("The requested trip does not exist.")
class TripStillRecordingException : IllegalStateException("Stop the trip before exporting it.")
class TripDeleteRecordingException : IllegalStateException("Stop the trip before deleting it.")

data class RawSample(
    val sensorKey: String,
    val elapsedNs: Long,
    val utcMs: Long,
    val accuracy: Int,
    val values: FloatArray,
)

data class GpsSample(
    val elapsedNs: Long,
    val utcMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double?,
    val speedMps: Float?,
    val bearingDeg: Float?,
    val horizontalAccuracyM: Float?,
    val verticalAccuracyM: Float?,
    val speedAccuracyMps: Float?,
    val bearingAccuracyDeg: Float?,
    val provider: String,
)

class TripDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createVehiclesTable(db)
        createMountsTable(db)
        db.execSQL("ALTER TABLE mount_profiles ADD COLUMN revision INTEGER NOT NULL DEFAULT 1")
        createCalibrationsTable(db)
        addCalibrationSensorColumns(db)
        db.execSQL(
            """
            CREATE TABLE trips (
              id TEXT PRIMARY KEY NOT NULL,
              state TEXT NOT NULL,
              started_utc_ms INTEGER NOT NULL,
              started_elapsed_ns INTEGER NOT NULL,
              ended_utc_ms INTEGER,
              ended_elapsed_ns INTEGER,
              accepted_samples INTEGER NOT NULL DEFAULT 0,
              saved_samples INTEGER NOT NULL DEFAULT 0,
              dropped_samples INTEGER NOT NULL DEFAULT 0,
              error TEXT,
              vehicle_id TEXT REFERENCES vehicles(id) ON DELETE SET NULL,
              vehicle_name TEXT,
              vehicle_kind TEXT,
              mount_id TEXT REFERENCES mount_profiles(id) ON DELETE SET NULL,
              mount_name TEXT,
              mount_qw REAL,
              mount_qx REAL,
              mount_qy REAL,
              mount_qz REAL,
              calibration_id TEXT REFERENCES calibrations(id) ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE sensors (
              sensor_key TEXT PRIMARY KEY NOT NULL,
              android_type INTEGER NOT NULL,
              name TEXT NOT NULL,
              vendor TEXT NOT NULL,
              version INTEGER NOT NULL,
              resolution REAL NOT NULL,
              max_range REAL NOT NULL,
              power_ma REAL NOT NULL,
              min_delay_us INTEGER NOT NULL,
              max_delay_us INTEGER NOT NULL,
              reporting_mode INTEGER NOT NULL,
              wake_up INTEGER NOT NULL,
              classification TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE raw_measurements (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              trip_id TEXT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
              sensor_key TEXT NOT NULL REFERENCES sensors(sensor_key),
              elapsed_ns INTEGER NOT NULL,
              utc_ms INTEGER NOT NULL,
              accuracy INTEGER NOT NULL,
              value_0 REAL NOT NULL,
              value_1 REAL,
              value_2 REAL,
              value_3 REAL,
              value_4 REAL,
              values_blob BLOB
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX raw_measurements_trip_time ON raw_measurements(trip_id, elapsed_ns, id)",
        )
        db.execSQL(
            """
            CREATE TABLE gps_measurements (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              trip_id TEXT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
              elapsed_ns INTEGER NOT NULL,
              utc_ms INTEGER NOT NULL,
              latitude REAL NOT NULL,
              longitude REAL NOT NULL,
              altitude_m REAL,
              speed_mps REAL,
              bearing_deg REAL,
              horizontal_accuracy_m REAL,
              vertical_accuracy_m REAL,
              speed_accuracy_mps REAL,
              bearing_accuracy_deg REAL,
              provider TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX gps_measurements_trip_time ON gps_measurements(trip_id, elapsed_ns, id)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2 && newVersion >= 2) {
            db.execSQL("ALTER TABLE raw_measurements ADD COLUMN values_blob BLOB")
        }
        if (oldVersion < 3 && newVersion >= 3) {
            createVehiclesTable(db)
            db.execSQL("ALTER TABLE trips ADD COLUMN vehicle_id TEXT REFERENCES vehicles(id) ON DELETE SET NULL")
            db.execSQL("ALTER TABLE trips ADD COLUMN vehicle_name TEXT")
            db.execSQL("ALTER TABLE trips ADD COLUMN vehicle_kind TEXT")
        }
        if (oldVersion < 4 && newVersion >= 4) {
            createMountsTable(db)
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_id TEXT REFERENCES mount_profiles(id) ON DELETE SET NULL")
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_name TEXT")
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_qw REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_qx REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_qy REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_qz REAL")
        }
        if (oldVersion < 5 && newVersion >= 5) {
            db.execSQL("ALTER TABLE mount_profiles ADD COLUMN revision INTEGER NOT NULL DEFAULT 1")
            createCalibrationsTable(db)
            db.execSQL("ALTER TABLE trips ADD COLUMN calibration_id TEXT REFERENCES calibrations(id) ON DELETE SET NULL")
        }
        if (oldVersion < 6 && newVersion >= 6) {
            addCalibrationSensorColumns(db)
        }
        if (newVersion > DATABASE_VERSION) {
            throw IllegalStateException("No migration exists to database version $newVersion.")
        }
    }

    private fun createVehiclesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE vehicles (
              id TEXT PRIMARY KEY NOT NULL,
              name TEXT NOT NULL,
              kind TEXT NOT NULL CHECK (kind IN ('car', 'motorcycle')),
              created_utc_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createCalibrationsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE calibrations (
              id TEXT PRIMARY KEY NOT NULL,
              mount_id TEXT REFERENCES mount_profiles(id) ON DELETE SET NULL,
              mount_revision INTEGER NOT NULL,
              created_utc_ms INTEGER NOT NULL,
              sample_count INTEGER NOT NULL,
              duration_ns INTEGER NOT NULL,
              quality REAL NOT NULL,
              accel_x REAL NOT NULL, accel_y REAL NOT NULL, accel_z REAL NOT NULL,
              gravity_x REAL NOT NULL, gravity_y REAL NOT NULL, gravity_z REAL NOT NULL,
              gyro_x REAL NOT NULL, gyro_y REAL NOT NULL, gyro_z REAL NOT NULL,
              accel_deviation REAL NOT NULL, gyro_deviation REAL NOT NULL,
              algorithm_version TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun addCalibrationSensorColumns(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE calibrations ADD COLUMN accelerometer_key TEXT")
        db.execSQL("ALTER TABLE calibrations ADD COLUMN gravity_key TEXT")
        db.execSQL("ALTER TABLE calibrations ADD COLUMN gyroscope_key TEXT")
    }

    private fun createMountsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE mount_profiles (
              id TEXT PRIMARY KEY NOT NULL,
              vehicle_id TEXT NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
              name TEXT NOT NULL,
              qw REAL NOT NULL,
              qx REAL NOT NULL,
              qy REAL NOT NULL,
              qz REAL NOT NULL,
              created_utc_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    fun createTrip(utcMs: Long, elapsedNs: Long, vehicleId: String?, mountId: String?): String {
        val vehicle = if (vehicleId == null) {
            null
        } else {
            vehicleById(vehicleId) ?: throw IllegalArgumentException("The selected vehicle does not exist.")
        }
        val mount = if (mountId == null) null else {
            val selected = mountById(mountId) ?: throw IllegalArgumentException("The selected mount does not exist.")
            require(selected.vehicleId == vehicleId) { "The selected mount belongs to another vehicle." }
            selected
        }
        val tripId = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("id", tripId)
            put("state", "recording")
            put("started_utc_ms", utcMs)
            put("started_elapsed_ns", elapsedNs)
            if (vehicle != null) {
                put("vehicle_id", vehicle.id)
                put("vehicle_name", vehicle.name)
                put("vehicle_kind", vehicle.kind)
            }
            if (mount != null) {
                put("mount_id", mount.id)
                put("mount_name", mount.name)
                put("mount_qw", mount.phoneToVehicle.w)
                put("mount_qx", mount.phoneToVehicle.x)
                put("mount_qy", mount.phoneToVehicle.y)
                put("mount_qz", mount.phoneToVehicle.z)
                latestCalibration(mount)?.let { put("calibration_id", it.id) }
            }
        }

        writableDatabase.insertOrThrow("trips", null, values)
        return tripId
    }

    fun vehicleProfiles(): List<VehicleProfile> {
        readableDatabase.query(
            "vehicles",
            arrayOf("id", "name", "kind", "created_utc_ms"),
            null,
            null,
            null,
            null,
            "name COLLATE NOCASE ASC, id ASC",
            MAX_VEHICLES.toString(),
        ).use { cursor ->
            val vehicles = mutableListOf<VehicleProfile>()
            while (cursor.moveToNext()) vehicles.add(cursor.toVehicleProfile())
            return vehicles
        }
    }

    fun createVehicle(input: VehicleProfileInput, utcMs: Long): VehicleProfile {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val count = db.rawQuery("SELECT COUNT(*) FROM vehicles", null).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getLong(0)
            }
            if (count >= MAX_VEHICLES) throw VehicleLimitException()
            val vehicle = VehicleProfile(UUID.randomUUID().toString(), input.name, input.kind, utcMs)
            db.insertOrThrow(
                "vehicles",
                null,
                ContentValues().apply {
                    put("id", vehicle.id)
                    put("name", vehicle.name)
                    put("kind", vehicle.kind)
                    put("created_utc_ms", vehicle.createdUtcMs)
                },
            )
            db.setTransactionSuccessful()
            return vehicle
        } finally {
            db.endTransaction()
        }
    }

    fun updateVehicle(id: String, input: VehicleProfileInput): Boolean {
        val values = ContentValues().apply {
            put("name", input.name)
            put("kind", input.kind)
        }
        return writableDatabase.update("vehicles", values, "id = ?", arrayOf(id)) == 1
    }

    fun deleteVehicle(id: String): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val isInUse = db.query(
                "trips",
                arrayOf("id"),
                "vehicle_id = ? AND state = ?",
                arrayOf(id, "recording"),
                null,
                null,
                null,
                "1",
            ).use { it.moveToFirst() }
            if (isInUse) throw VehicleInUseException()
            val deleted = db.delete("vehicles", "id = ?", arrayOf(id)) == 1
            db.setTransactionSuccessful()
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    private fun vehicleById(id: String): VehicleProfile? {
        readableDatabase.query(
            "vehicles",
            arrayOf("id", "name", "kind", "created_utc_ms"),
            "id = ?",
            arrayOf(id),
            null,
            null,
            null,
            "1",
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toVehicleProfile() else null
        }
    }

    fun mountProfiles(vehicleId: String): List<MountProfile> =
        readableDatabase.query(
            "mount_profiles",
            arrayOf("id", "name", "vehicle_id", "qw", "qx", "qy", "qz", "created_utc_ms", "revision"),
            "vehicle_id = ?",
            arrayOf(vehicleId),
            null, null, "name COLLATE NOCASE ASC, id ASC",
            MAX_MOUNTS.toString(),
        ).use { cursor ->
            val mounts = mutableListOf<MountProfile>()
            while (cursor.moveToNext()) mounts.add(cursor.toMountProfile())
            mounts
        }

    fun saveMount(id: String?, input: MountProfileInput, utcMs: Long): String {
        val db = writableDatabase
        db.beginTransaction()
        try {
            require(vehicleById(input.vehicleId) != null) { "The selected vehicle does not exist." }
            val values = ContentValues().apply {
                put("name", input.name)
                put("vehicle_id", input.vehicleId)
                put("qw", input.phoneToVehicle.w)
                put("qx", input.phoneToVehicle.x)
                put("qy", input.phoneToVehicle.y)
                put("qz", input.phoneToVehicle.z)
            }
            val mountId = if (id == null) {
                val count = db.rawQuery("SELECT COUNT(*) FROM mount_profiles", null).use { cursor ->
                    check(cursor.moveToFirst())
                    cursor.getLong(0)
                }
                if (count >= MAX_MOUNTS) throw MountLimitException()
                UUID.randomUUID().toString().also {
                    values.put("id", it)
                    values.put("created_utc_ms", utcMs)
                    db.insertOrThrow("mount_profiles", null, values)
                }
            } else {
                val existing = mountById(id) ?: throw IllegalArgumentException("The selected mount does not exist.")
                require(existing.vehicleId == input.vehicleId) { "A mount cannot be moved to another vehicle." }
                ensureMountNotInUse(db, id)
                if (existing.phoneToVehicle != input.phoneToVehicle) {
                    values.put("revision", existing.revision + 1)
                }
                check(db.update("mount_profiles", values, "id = ?", arrayOf(id)) == 1)
                id
            }
            db.setTransactionSuccessful()
            return mountId
        } finally {
            db.endTransaction()
        }
    }

    fun deleteMount(id: String): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ensureMountNotInUse(db, id)
            val deleted = db.delete("mount_profiles", "id = ?", arrayOf(id)) == 1
            db.setTransactionSuccessful()
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    private fun ensureMountNotInUse(db: SQLiteDatabase, id: String) {
        val inUse = db.query(
            "trips", arrayOf("id"), "mount_id = ? AND state = ?",
            arrayOf(id, "recording"), null, null, null, "1",
        ).use { it.moveToFirst() }
        if (inUse) throw MountInUseException()
    }

    fun mountById(id: String): MountProfile? =
        readableDatabase.query(
            "mount_profiles",
            arrayOf("id", "name", "vehicle_id", "qw", "qx", "qy", "qz", "created_utc_ms", "revision"),
            "id = ?", arrayOf(id), null, null, null, "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toMountProfile() else null }

    fun latestCalibration(mount: MountProfile): SavedCalibration? =
        readableDatabase.query(
            "calibrations", arrayOf("id", "created_utc_ms", "sample_count", "quality"),
            "mount_id = ? AND mount_revision = ?",
            arrayOf(mount.id, mount.revision.toString()), null, null,
            "rowid DESC", "1",
        ).use { cursor ->
            if (cursor.moveToFirst()) SavedCalibration(
                cursor.getString(0), cursor.getLong(1), cursor.getInt(2), cursor.getDouble(3),
            ) else null
        }

    fun saveCalibration(
        mount: MountProfile,
        result: CalibrationResult,
        sampleCount: Int,
        durationNs: Long,
        utcMs: Long,
        sensorKeys: CalibrationSensorKeys,
    ): SavedCalibration {
        require(result.accepted && sampleCount > 1 && durationNs > 0) { "Calibration was not accepted." }
        require(
            sensorKeys.accelerometer.isNotBlank() && sensorKeys.gravity.isNotBlank() && sensorKeys.gyroscope.isNotBlank(),
        ) { "Calibration sensor identities are required." }
        val acceleration = requireNotNull(result.accelerationMean)
        val gravity = requireNotNull(result.gravityMean)
        val gyro = requireNotNull(result.gyroscopeBias)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = mountById(mount.id)
            if (current == null || current.revision != mount.revision || current.vehicleId != mount.vehicleId) {
                throw CalibrationStaleException()
            }
            ensureMountNotInUse(db, mount.id)
            val saved = SavedCalibration(UUID.randomUUID().toString(), utcMs, sampleCount, result.quality)
            db.insertOrThrow("calibrations", null, ContentValues().apply {
                put("id", saved.id)
                put("mount_id", mount.id)
                put("mount_revision", mount.revision)
                put("created_utc_ms", saved.createdUtcMs)
                put("sample_count", sampleCount)
                put("duration_ns", durationNs)
                put("quality", result.quality)
                put("accel_x", acceleration.x); put("accel_y", acceleration.y); put("accel_z", acceleration.z)
                put("gravity_x", gravity.x); put("gravity_y", gravity.y); put("gravity_z", gravity.z)
                put("gyro_x", gyro.x); put("gyro_y", gyro.y); put("gyro_z", gyro.z)
                put("accel_deviation", requireNotNull(result.accelerationDeviation))
                put("gyro_deviation", requireNotNull(result.gyroscopeDeviation))
                put("algorithm_version", "stationary-v1")
                put("accelerometer_key", sensorKeys.accelerometer)
                put("gravity_key", sensorKeys.gravity)
                put("gyroscope_key", sensorKeys.gyroscope)
            })
            db.setTransactionSuccessful()
            return saved
        } finally {
            db.endTransaction()
        }
    }

    fun recordSensor(sensor: Sensor, sensorKey: String) {
        val values = ContentValues().apply {
            put("sensor_key", sensorKey)
            put("android_type", sensor.type)
            put("name", sensor.name)
            put("vendor", sensor.vendor)
            put("version", sensor.version)
            put("resolution", sensor.resolution)
            put("max_range", sensor.maximumRange)
            put("power_ma", sensor.power)
            put("min_delay_us", sensor.minDelay)
            put("max_delay_us", sensor.maxDelay)
            put("reporting_mode", sensor.reportingMode)
            put("wake_up", if (sensor.isWakeUpSensor) 1 else 0)
            put("classification", "unknown")
        }
        val db = writableDatabase
        val inserted = db.insertWithOnConflict(
            "sensors",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE,
        )
        if (inserted == -1L) {
            db.update("sensors", values, "sensor_key = ?", arrayOf(sensorKey))
        }
    }

    fun insertRawBatch(tripId: String, samples: List<RawSample>) {
        insertBatch(tripId, samples, emptyList())
    }

    fun insertGpsBatch(tripId: String, samples: List<GpsSample>) {
        insertBatch(tripId, emptyList(), samples)
    }

    fun insertBatch(tripId: String, rawSamples: List<RawSample>, gpsSamples: List<GpsSample>) {
        if (rawSamples.isEmpty() && gpsSamples.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            insertRawRows(db, tripId, rawSamples)
            insertGpsRows(db, tripId, gpsSamples)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertRawRows(db: SQLiteDatabase, tripId: String, samples: List<RawSample>) {
        if (samples.isEmpty()) return
        val statement = db.compileStatement(
            """
            INSERT INTO raw_measurements
              (trip_id, sensor_key, elapsed_ns, utc_ms, accuracy,
               value_0, value_1, value_2, value_3, value_4, values_blob)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        )
        try {
            for (sample in samples) {
                statement.clearBindings()
                statement.bindString(1, tripId)
                statement.bindString(2, sample.sensorKey)
                statement.bindLong(3, sample.elapsedNs)
                statement.bindLong(4, sample.utcMs)
                statement.bindLong(5, sample.accuracy.toLong())
                for (index in 0..4) {
                    if (index < sample.values.size) {
                        statement.bindDouble(index + 6, sample.values[index].toDouble())
                    } else {
                        statement.bindNull(index + 6)
                    }
                }
                statement.bindBlob(11, RawValuesCodec.encode(sample.values))
                statement.executeInsert()
            }
        } finally {
            statement.close()
        }
    }

    private fun insertGpsRows(db: SQLiteDatabase, tripId: String, samples: List<GpsSample>) {
        if (samples.isEmpty()) return
        val statement = db.compileStatement(
            """
            INSERT INTO gps_measurements
              (trip_id, elapsed_ns, utc_ms, latitude, longitude, altitude_m,
               speed_mps, bearing_deg, horizontal_accuracy_m, vertical_accuracy_m,
               speed_accuracy_mps, bearing_accuracy_deg, provider)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        )
        try {
            for (sample in samples) {
                statement.clearBindings()
                statement.bindString(1, tripId)
                statement.bindLong(2, sample.elapsedNs)
                statement.bindLong(3, sample.utcMs)
                statement.bindDouble(4, sample.latitude)
                statement.bindDouble(5, sample.longitude)
                bindNullableDouble(statement, 6, sample.altitudeM)
                bindNullableDouble(statement, 7, sample.speedMps?.toDouble())
                bindNullableDouble(statement, 8, sample.bearingDeg?.toDouble())
                bindNullableDouble(statement, 9, sample.horizontalAccuracyM?.toDouble())
                bindNullableDouble(statement, 10, sample.verticalAccuracyM?.toDouble())
                bindNullableDouble(statement, 11, sample.speedAccuracyMps?.toDouble())
                bindNullableDouble(statement, 12, sample.bearingAccuracyDeg?.toDouble())
                statement.bindString(13, sample.provider)
                statement.executeInsert()
            }
        } finally {
            statement.close()
        }
    }

    fun updateCounters(
        tripId: String,
        accepted: Long,
        saved: Long,
        dropped: Long,
        error: String? = null,
    ) {
        val values = ContentValues().apply {
            put("accepted_samples", accepted)
            put("saved_samples", saved)
            put("dropped_samples", dropped)
            if (error != null) put("error", error)
        }
        writableDatabase.update("trips", values, "id = ?", arrayOf(tripId))
    }

    fun finishTrip(tripId: String, state: String, utcMs: Long, elapsedNs: Long, error: String?) {
        val values = ContentValues().apply {
            put("state", state)
            put("ended_utc_ms", utcMs)
            put("ended_elapsed_ns", elapsedNs)
            if (error != null) put("error", error)
        }
        writableDatabase.update("trips", values, "id = ?", arrayOf(tripId))
    }

    fun latestTrip(): TripRow? {
        readableDatabase.query(
            "trips",
            arrayOf("id", "state", "accepted_samples", "saved_samples", "dropped_samples", "error"),
            null,
            null,
            null,
            null,
            "started_utc_ms DESC",
            "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return cursor.toTripRow()
        }
    }

    fun tripHistory(
        beforeStartedUtcMs: Long?,
        beforeId: String?,
        search: String?,
        limit: Int,
    ): List<TripHistoryRow> {
        require(limit in 1..101)
        require((beforeStartedUtcMs == null) == (beforeId == null))
        require(search == null || search.length <= 128)
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (beforeId != null) {
            clauses.add("(started_utc_ms < ? OR (started_utc_ms = ? AND id < ?))")
            args.addAll(listOf(beforeStartedUtcMs.toString(), beforeStartedUtcMs.toString(), beforeId))
        }
        if (!search.isNullOrBlank()) {
            clauses.add("(instr(lower(coalesce(vehicle_name, '')), lower(?)) > 0 OR instr(lower(id), lower(?)) > 0)")
            args.addAll(listOf(search, search))
        }
        readableDatabase.query(
            "trips",
            arrayOf(
                "id", "state", "started_utc_ms", "started_elapsed_ns", "ended_elapsed_ns",
                "accepted_samples", "saved_samples", "dropped_samples", "error",
                "vehicle_name", "vehicle_kind",
            ),
            clauses.takeIf { it.isNotEmpty() }?.joinToString(" AND "),
            args.takeIf { it.isNotEmpty() }?.toTypedArray(),
            null,
            null,
            "started_utc_ms DESC, id DESC",
            limit.toString(),
        ).use { cursor ->
            val rows = mutableListOf<TripHistoryRow>()
            while (cursor.moveToNext()) {
                val startNs = cursor.getLong(3)
                val endNs = if (cursor.isNull(4)) null else cursor.getLong(4)
                rows.add(
                    TripHistoryRow(
                        id = cursor.getString(0),
                        state = cursor.getString(1),
                        startedUtcMs = cursor.getLong(2),
                        durationMs = if (endNs != null && endNs >= startNs) {
                            (endNs - startNs) / 1_000_000L
                        } else {
                            null
                        },
                        acceptedSamples = cursor.getLong(5),
                        savedSamples = cursor.getLong(6),
                        droppedSamples = cursor.getLong(7),
                        error = if (cursor.isNull(8)) null else cursor.getString(8),
                        vehicleName = if (cursor.isNull(9)) null else cursor.getString(9),
                        vehicleKind = if (cursor.isNull(10)) null else cursor.getString(10),
                    ),
                )
            }
            return rows
        }
    }

    fun deleteTrip(tripId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val state = db.query(
                "trips", arrayOf("state"), "id = ?", arrayOf(tripId), null, null, null, "1",
            ).use { cursor ->
                if (!cursor.moveToFirst()) throw TripNotFoundException()
                cursor.getString(0)
            }
            if (state == "recording") throw TripDeleteRecordingException()
            if (db.delete("trips", "id = ?", arrayOf(tripId)) != 1) {
                throw SQLiteException("The trip could not be deleted.")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun gnssSummary(tripId: String): GnssSummary? {
        val db = readableDatabase
        val tripExists = db.query(
            "trips",
            arrayOf("id"),
            "id = ?",
            arrayOf(tripId),
            null,
            null,
            null,
            "1",
        ).use { it.moveToFirst() }
        if (!tripExists) return null

        val statistics = GnssStatistics()
        db.query(
            "gps_measurements",
            arrayOf(
                "elapsed_ns", "latitude", "longitude", "horizontal_accuracy_m", "speed_mps",
                "speed_accuracy_mps", "altitude_m", "vertical_accuracy_m",
            ),
            "trip_id = ?",
            arrayOf(tripId),
            null,
            null,
            "elapsed_ns ASC, id ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                statistics.add(
                    GnssFix(
                        elapsedNs = cursor.getLong(0),
                        latitude = cursor.getDouble(1),
                        longitude = cursor.getDouble(2),
                        horizontalAccuracyM = if (cursor.isNull(3)) null else cursor.getDouble(3),
                        speedMps = if (cursor.isNull(4)) null else cursor.getDouble(4),
                        speedAccuracyMps = if (cursor.isNull(5)) null else cursor.getDouble(5),
                        altitudeM = if (cursor.isNull(6)) null else cursor.getDouble(6),
                        verticalAccuracyM = if (cursor.isNull(7)) null else cursor.getDouble(7),
                    ),
                )
            }
        }
        return statistics.summary()
    }

    fun leanSummary(tripId: String): TripLeanSummary {
        val db = readableDatabase
        val configuration = db.query(
            "trips",
            arrayOf("state", "vehicle_kind", "mount_qw", "mount_qx", "mount_qy", "mount_qz", "calibration_id"),
            "id = ?", arrayOf(tripId), null, null, null, "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) throw TripNotFoundException()
            if (cursor.getString(0) == "recording") throw TripStillRecordingException()
            val rotation = if ((2..5).any { cursor.isNull(it) }) null else Quaternion(
                cursor.getDouble(2), cursor.getDouble(3), cursor.getDouble(4), cursor.getDouble(5),
            )
            Triple(cursor.nullableText(1), rotation, cursor.nullableText(6))
        }
        if (configuration.first != "motorcycle") {
            return TripLeanSummary("A motorcycle profile must have been selected for this trip.", null, null)
        }
        val orientation = configuration.second
            ?: return TripLeanSummary("No mount orientation was saved for this trip.", null, null)
        val calibrationId = configuration.third
            ?: return TripLeanSummary("No stationary calibration was associated with this trip.", null, null)
        val calibration = db.query(
            "calibrations",
            arrayOf("gyro_x", "gyro_y", "gyro_z", "quality", "accelerometer_key", "gravity_key", "gyroscope_key"),
            "id = ?", arrayOf(calibrationId), null, null, null, "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) throw IOException("The trip calibration is missing.")
            if ((4..6).any { cursor.isNull(it) }) null else Triple(
                Vec3(cursor.getDouble(0), cursor.getDouble(1), cursor.getDouble(2)),
                cursor.getDouble(3),
                CalibrationSensorKeys(cursor.getString(4), cursor.getString(5), cursor.getString(6)),
            )
        } ?: return TripLeanSummary(
            "This older calibration does not identify its sensors. Recalibrate before a new trip.", null, null,
        )
        val keys = calibration.third
        val calculator = LeanSummaryCalculator(orientation, calibration.first, calibration.second)
        db.rawQuery(
            """
            SELECT sensor_key, elapsed_ns, accuracy, value_0, value_1, value_2
            FROM raw_measurements WHERE trip_id = ? AND sensor_key IN (?, ?, ?)
            ORDER BY elapsed_ns ASC, id ASC
            """.trimIndent(),
            arrayOf(tripId, keys.accelerometer, keys.gravity, keys.gyroscope),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val value = if (
                    cursor.getInt(2) == SensorManager.SENSOR_STATUS_UNRELIABLE ||
                    cursor.isNull(3) || cursor.isNull(4) || cursor.isNull(5)
                ) null else Vec3(cursor.getDouble(3), cursor.getDouble(4), cursor.getDouble(5))
                val timestamp = cursor.getLong(1)
                when (cursor.getString(0)) {
                    keys.accelerometer -> calculator.addAcceleration(timestamp, value)
                    keys.gravity -> calculator.addGravity(timestamp, value)
                    keys.gyroscope -> calculator.addGyroscope(timestamp, value)
                }
            }
        }
        return TripLeanSummary(null, keys, calculator.summary())
    }

    fun timelinePage(tripId: String, after: TimelineCursor?, limit: Int, gpsOnly: Boolean = false): TripTimelinePage {
        require(limit in 1..100)
        val db = readableDatabase
        val started = db.query(
            "trips", arrayOf("state", "started_elapsed_ns"),
            "id = ?", arrayOf(tripId), null, null, null, "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) throw TripNotFoundException()
            if (cursor.getString(0) == "recording") throw TripStillRecordingException()
            cursor.getLong(1)
        }
        fun predicate(source: Int): Pair<String, List<String>> {
            if (after == null) return "" to emptyList()
            val time = after.elapsedNs.toString()
            return when {
                source < after.source -> " AND r.elapsed_ns > ?" to listOf(time)
                source > after.source -> " AND r.elapsed_ns >= ?" to listOf(time)
                else -> " AND (r.elapsed_ns > ? OR (r.elapsed_ns = ? AND r.id > ?))" to
                    listOf(time, time, after.id.toString())
            }
        }
        val (sensorWhere, sensorArgs) = predicate(0)
        val sensorRows = if (gpsOnly) emptyList() else db.rawQuery(
            """
            SELECT r.elapsed_ns, r.id, r.sensor_key, s.android_type,
              r.value_0, r.value_1, r.value_2, r.accuracy
            FROM raw_measurements r JOIN sensors s ON s.sensor_key = r.sensor_key
            WHERE r.trip_id = ? AND s.android_type IN (1, 4, 9)$sensorWhere
            ORDER BY r.elapsed_ns ASC, r.id ASC LIMIT ?
            """.trimIndent(),
            (listOf(tripId) + sensorArgs + (limit + 1).toString()).toTypedArray(),
        ).use { cursor ->
            val rows = mutableListOf<TimelineRecord>()
            while (cursor.moveToNext()) {
                rows.add(TimelineRecord(
                    TimelineCursor(cursor.getLong(0), 0, cursor.getLong(1)),
                    cursor.getString(2), cursor.getInt(3),
                    cursor.nullableDouble(4), cursor.nullableDouble(5), cursor.nullableDouble(6),
                    null, null, null, cursor.nullableDouble(7),
                ))
            }
            rows
        }
        val (gpsWhere, gpsArgs) = predicate(1)
        val gpsRows = db.rawQuery(
            """
            SELECT r.elapsed_ns, r.id, r.latitude, r.longitude, r.speed_mps, r.horizontal_accuracy_m
            FROM gps_measurements r WHERE r.trip_id = ?$gpsWhere
            ORDER BY r.elapsed_ns ASC, r.id ASC LIMIT ?
            """.trimIndent(),
            (listOf(tripId) + gpsArgs + (limit + 1).toString()).toTypedArray(),
        ).use { cursor ->
            val rows = mutableListOf<TimelineRecord>()
            while (cursor.moveToNext()) {
                rows.add(TimelineRecord(
                    TimelineCursor(cursor.getLong(0), 1, cursor.getLong(1)),
                    null, null, null, null, null, cursor.nullableDouble(2), cursor.nullableDouble(3),
                    cursor.nullableDouble(4), cursor.nullableDouble(5),
                ))
            }
            rows
        }
        return TripTimelinePage(started, TimelinePages.merge(sensorRows, gpsRows, limit))
    }

    fun motionSummary(tripId: String): TripMotionSummary {
        val db = readableDatabase
        val configuration = db.query(
            "trips",
            arrayOf("state", "mount_qw", "mount_qx", "mount_qy", "mount_qz", "calibration_id"),
            "id = ?", arrayOf(tripId), null, null, null, "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) throw TripNotFoundException()
            if (cursor.getString(0) == "recording") throw TripStillRecordingException()
            val rotation = if ((1..4).any { cursor.isNull(it) }) null else Quaternion(
                cursor.getDouble(1), cursor.getDouble(2), cursor.getDouble(3), cursor.getDouble(4),
            )
            rotation to !cursor.isNull(5)
        }
        val rotation = configuration.first
            ?: return TripMotionSummary("No mount orientation was saved for this trip.", null, null, false, null)
        val accelerometer = mostRecordedSensor(db, tripId, Sensor.TYPE_ACCELEROMETER)
        val gravity = mostRecordedSensor(db, tripId, Sensor.TYPE_GRAVITY)
        if (accelerometer == null || gravity == null) {
            return TripMotionSummary(
                "The trip does not contain both accelerometer and gravity data.",
                accelerometer, gravity, configuration.second, null,
            )
        }
        val calculator = MotionSummaryCalculator(rotation)
        db.rawQuery(
            """
            SELECT sensor_key, elapsed_ns, accuracy, value_0, value_1, value_2
            FROM raw_measurements WHERE trip_id = ? AND sensor_key IN (?, ?)
            ORDER BY elapsed_ns ASC, id ASC
            """.trimIndent(),
            arrayOf(tripId, accelerometer, gravity),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val value = if (
                    cursor.getInt(2) == SensorManager.SENSOR_STATUS_UNRELIABLE ||
                    cursor.isNull(3) || cursor.isNull(4) || cursor.isNull(5)
                ) null else Vec3(cursor.getDouble(3), cursor.getDouble(4), cursor.getDouble(5))
                if (cursor.getString(0) == gravity) {
                    calculator.addGravity(cursor.getLong(1), value)
                } else {
                    calculator.addAcceleration(cursor.getLong(1), value)
                }
            }
        }
        return TripMotionSummary(null, accelerometer, gravity, configuration.second, calculator.finish())
    }

    private fun mostRecordedSensor(db: SQLiteDatabase, tripId: String, type: Int): String? =
        db.rawQuery(
            """
            SELECT r.sensor_key FROM raw_measurements r
            JOIN sensors s ON s.sensor_key = r.sensor_key
            WHERE r.trip_id = ? AND s.android_type = ?
            GROUP BY r.sensor_key ORDER BY COUNT(*) DESC, r.sensor_key ASC LIMIT 1
            """.trimIndent(),
            arrayOf(tripId, type.toString()),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    fun exportGpx(tripId: String, openWriter: () -> Writer): GpxExportResult {
        val db = readableDatabase
        readExportTrip(db, tripId)
        return openWriter().use { writer -> writeGpx(db, tripId, writer) }
    }

    private fun writeGpx(db: SQLiteDatabase, tripId: String, writer: Writer): GpxExportResult =
        db.query(
            "gps_measurements",
            arrayOf("elapsed_ns", "utc_ms", "latitude", "longitude", "altitude_m"),
            "trip_id = ?",
            arrayOf(tripId),
            null,
            null,
            "elapsed_ns ASC, id ASC",
        ).use { cursor ->
            val points = generateSequence {
                if (!cursor.moveToNext()) {
                    null
                } else {
                    GpxPoint(
                        elapsedNs = cursor.getLong(0),
                        utcMs = cursor.getLong(1),
                        latitude = cursor.getDouble(2),
                        longitude = cursor.getDouble(3),
                        altitudeM = if (cursor.isNull(4)) null else cursor.getDouble(4),
                    )
                }
            }
            GpxWriter.write(writer, points)
        }

    fun exportCsv(tripId: String, openWriter: () -> Writer): Long =
        exportRecords(tripId) { records ->
            openWriter().use { writer -> CsvWriter.write(writer, records) }
        }

    fun exportJson(tripId: String, openWriter: () -> Writer): Long =
        exportRecords(tripId) { records ->
            openWriter().use { writer -> JsonExportWriter.write(writer, records) }
        }

    fun exportArchive(tripId: String, openStream: () -> OutputStream): ArchiveExportResult {
        val db = readableDatabase
        readExportTrip(db, tripId)
        return ArchiveWriter.write(
            openStream(),
            writeJson = { writer ->
                exportRecords(tripId) { records -> JsonExportWriter.write(writer, records) }
            },
            writeGpx = { writer -> writeGpx(db, tripId, writer) },
        )
    }

    private fun exportRecords(tripId: String, consume: (ExportRecords) -> Long): Long {
        val db = readableDatabase
        val trip = readExportTrip(db, tripId)
        return consume { emit ->
                emit(trip)
                db.rawQuery(
                    """
                    SELECT DISTINCT s.sensor_key, s.android_type, s.name, s.vendor, s.version,
                      s.resolution, s.max_range, s.power_ma, s.min_delay_us, s.max_delay_us,
                      s.reporting_mode, s.wake_up, s.classification
                    FROM sensors s JOIN raw_measurements r ON r.sensor_key = s.sensor_key
                    WHERE r.trip_id = ? ORDER BY s.sensor_key
                    """.trimIndent(),
                    arrayOf(tripId),
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        emit(
                            mapOf(
                                "record_type" to "sensor", "trip_id" to tripId,
                                "sensor_key" to cursor.getString(0), "sensor_type" to cursor.longText(1),
                                "sensor_name" to cursor.getString(2), "sensor_vendor" to cursor.getString(3),
                                "sensor_version" to cursor.longText(4), "resolution" to cursor.doubleText(5),
                                "max_range" to cursor.doubleText(6), "power_ma" to cursor.doubleText(7),
                                "min_delay_us" to cursor.longText(8), "max_delay_us" to cursor.longText(9),
                                "reporting_mode" to cursor.longText(10), "wake_up" to cursor.longText(11),
                                "classification" to cursor.getString(12),
                            ),
                        )
                    }
                }
                db.query(
                    "raw_measurements",
                    arrayOf(
                        "id", "sensor_key", "elapsed_ns", "utc_ms", "accuracy",
                        "value_0", "value_1", "value_2", "value_3", "value_4", "values_blob",
                    ),
                    "trip_id = ?", arrayOf(tripId), null, null, "elapsed_ns ASC, id ASC",
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        emit(
                            mapOf(
                                "record_type" to "raw", "trip_id" to tripId,
                                "measurement_id" to cursor.longText(0), "sensor_key" to cursor.getString(1),
                                "elapsed_ns" to cursor.longText(2), "utc_ms" to cursor.longText(3),
                                "accuracy" to cursor.longText(4), "value_0" to cursor.doubleText(5),
                                "value_1" to cursor.doubleText(6), "value_2" to cursor.doubleText(7),
                                "value_3" to cursor.doubleText(8), "value_4" to cursor.doubleText(9),
                                "values_le_hex" to if (cursor.isNull(10)) null else bytesToHex(cursor.getBlob(10)),
                            ),
                        )
                    }
                }
                db.query(
                    "gps_measurements",
                    arrayOf(
                        "id", "elapsed_ns", "utc_ms", "latitude", "longitude", "altitude_m",
                        "speed_mps", "bearing_deg", "horizontal_accuracy_m", "vertical_accuracy_m",
                        "speed_accuracy_mps", "bearing_accuracy_deg", "provider",
                    ),
                    "trip_id = ?", arrayOf(tripId), null, null, "elapsed_ns ASC, id ASC",
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        emit(
                            mapOf(
                                "record_type" to "gps", "trip_id" to tripId,
                                "measurement_id" to cursor.longText(0), "elapsed_ns" to cursor.longText(1),
                                "utc_ms" to cursor.longText(2), "latitude" to cursor.doubleText(3),
                                "longitude" to cursor.doubleText(4), "altitude_m" to cursor.doubleText(5),
                                "speed_mps" to cursor.doubleText(6), "bearing_deg" to cursor.doubleText(7),
                                "horizontal_accuracy_m" to cursor.doubleText(8),
                                "vertical_accuracy_m" to cursor.doubleText(9),
                                "speed_accuracy_mps" to cursor.doubleText(10),
                                "bearing_accuracy_deg" to cursor.doubleText(11), "provider" to cursor.getString(12),
                            ),
                        )
                }
            }
        }
    }

    private fun readExportTrip(db: SQLiteDatabase, tripId: String): Map<String, String?> =
        db.query(
            "trips",
            arrayOf(
                "id", "state", "started_utc_ms", "started_elapsed_ns", "ended_utc_ms",
                "ended_elapsed_ns", "accepted_samples", "saved_samples", "dropped_samples",
                "error", "vehicle_id", "vehicle_name", "vehicle_kind",
                "mount_id", "mount_name", "mount_qw", "mount_qx", "mount_qy", "mount_qz",
                "calibration_id",
            ),
            "id = ?",
            arrayOf(tripId),
            null,
            null,
            null,
            "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) throw TripNotFoundException()
            if (cursor.getString(1) == "recording") throw TripStillRecordingException()
            mapOf(
                "record_type" to "trip", "trip_id" to cursor.getString(0),
                "trip_state" to cursor.getString(1), "started_utc_ms" to cursor.longText(2),
                "started_elapsed_ns" to cursor.longText(3), "ended_utc_ms" to cursor.longText(4),
                "ended_elapsed_ns" to cursor.longText(5), "accepted_samples" to cursor.longText(6),
                "saved_samples" to cursor.longText(7), "dropped_samples" to cursor.longText(8),
                "error" to cursor.nullableText(9), "vehicle_id" to cursor.nullableText(10),
                "vehicle_name" to cursor.nullableText(11), "vehicle_kind" to cursor.nullableText(12),
                "mount_id" to cursor.nullableText(13), "mount_name" to cursor.nullableText(14),
                "mount_qw" to cursor.doubleText(15), "mount_qx" to cursor.doubleText(16),
                "mount_qy" to cursor.doubleText(17), "mount_qz" to cursor.doubleText(18),
                "calibration_id" to cursor.nullableText(19),
            ) + (cursor.nullableText(19)?.let { readCalibrationFields(db, it) } ?: emptyMap())
        }

    private fun readCalibrationFields(db: SQLiteDatabase, id: String): Map<String, String?> =
        db.query(
            "calibrations",
            arrayOf(
                "created_utc_ms", "sample_count", "duration_ns", "quality",
                "accel_x", "accel_y", "accel_z", "gravity_x", "gravity_y", "gravity_z",
                "gyro_x", "gyro_y", "gyro_z", "accel_deviation", "gyro_deviation", "algorithm_version",
                "accelerometer_key", "gravity_key", "gyroscope_key",
            ),
            "id = ?", arrayOf(id), null, null, null, "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) throw IOException("The trip calibration is missing.")
            mapOf(
                "calibration_created_utc_ms" to cursor.longText(0),
                "calibration_sample_count" to cursor.longText(1),
                "calibration_duration_ns" to cursor.longText(2),
                "calibration_quality" to cursor.doubleText(3),
                "calibration_accel_x" to cursor.doubleText(4), "calibration_accel_y" to cursor.doubleText(5),
                "calibration_accel_z" to cursor.doubleText(6), "calibration_gravity_x" to cursor.doubleText(7),
                "calibration_gravity_y" to cursor.doubleText(8), "calibration_gravity_z" to cursor.doubleText(9),
                "calibration_gyro_x" to cursor.doubleText(10), "calibration_gyro_y" to cursor.doubleText(11),
                "calibration_gyro_z" to cursor.doubleText(12), "calibration_accel_deviation" to cursor.doubleText(13),
                "calibration_gyro_deviation" to cursor.doubleText(14),
                "calibration_algorithm" to cursor.getString(15),
                "calibration_accelerometer_key" to cursor.nullableText(16),
                "calibration_gravity_key" to cursor.nullableText(17),
                "calibration_gyroscope_key" to cursor.nullableText(18),
            )
        }

    private fun android.database.Cursor.longText(index: Int): String? =
        if (isNull(index)) null else getLong(index).toString()

    private fun android.database.Cursor.doubleText(index: Int): String? =
        if (isNull(index)) null else getDouble(index).toString()

    private fun android.database.Cursor.nullableDouble(index: Int): Double? =
        if (isNull(index)) null else getDouble(index)

    private fun android.database.Cursor.nullableText(index: Int): String? =
        if (isNull(index)) null else getString(index)

    private fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        val digits = "0123456789abcdef"
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }

    fun activeTrip(): TripRow? {
        readableDatabase.query(
            "trips",
            arrayOf("id", "state", "accepted_samples", "saved_samples", "dropped_samples", "error"),
            "state = ?",
            arrayOf("recording"),
            null,
            null,
            "started_utc_ms DESC",
            "1",
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return cursor.toTripRow()
        }
    }

    fun markInterrupted(tripId: String) {
        val values = ContentValues().apply { put("state", "interrupted") }
        writableDatabase.update("trips", values, "id = ?", arrayOf(tripId))
    }

    private fun bindNullableDouble(
        statement: android.database.sqlite.SQLiteStatement,
        index: Int,
        value: Double?,
    ) {
        if (value == null) statement.bindNull(index) else statement.bindDouble(index, value)
    }

    private fun android.database.Cursor.toTripRow() = TripRow(
        id = getString(0),
        state = getString(1),
        acceptedSamples = getLong(2),
        savedSamples = getLong(3),
        droppedSamples = getLong(4),
        error = if (isNull(5)) null else getString(5),
    )

    private fun android.database.Cursor.toVehicleProfile() = VehicleProfile(
        id = getString(0),
        name = getString(1),
        kind = getString(2),
        createdUtcMs = getLong(3),
    )

    private fun android.database.Cursor.toMountProfile() = MountProfile(
        id = getString(0),
        name = getString(1),
        vehicleId = getString(2),
        phoneToVehicle = Quaternion(getDouble(3), getDouble(4), getDouble(5), getDouble(6)),
        createdUtcMs = getLong(7),
        revision = getLong(8),
    )

    companion object {
        private const val DATABASE_NAME = "roadtrack.db"
        private const val DATABASE_VERSION = 6
        private const val MAX_VEHICLES = 100
        private const val MAX_MOUNTS = 100
    }
}

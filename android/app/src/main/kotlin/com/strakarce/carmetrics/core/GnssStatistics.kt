package com.strakarce.carmetrics.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class GnssFix(
    val elapsedNs: Long,
    val latitude: Double,
    val longitude: Double,
    val horizontalAccuracyM: Double?,
    val speedMps: Double?,
    val speedAccuracyMps: Double? = null,
    val altitudeM: Double? = null,
    val verticalAccuracyM: Double? = null,
)

data class GnssSummary(
    val distanceM: Double?,
    val coveredDurationMs: Long,
    val maxProviderSpeedMps: Double?,
    val meanCoveredSpeedMps: Double?,
    val stoppedDurationMs: Long?,
    val speedCoveredDurationMs: Long,
    val ascentM: Double?,
    val descentM: Double?,
    val altitudeCoveredDurationMs: Long,
    val validFixes: Long,
    val rejectedFixes: Long,
    val gaps: Long,
)

class GnssStatistics {
    private var anchor: GnssFix? = null
    private var previous: GnssFix? = null
    private var distanceM = 0.0
    private var coveredDurationNs = 0L
    private var hasValidInterval = false
    private var maximumSpeed: Double? = null
    private var speedCoveredDurationNs = 0L
    private var stoppedDurationNs = 0L
    private var altitudeAnchor: GnssFix? = null
    private var previousAltitude: GnssFix? = null
    private var altitudeCoveredDurationNs = 0L
    private var ascentM = 0.0
    private var descentM = 0.0
    private var validFixes = 0L
    private var rejectedFixes = 0L
    private var gaps = 0L

    fun add(fix: GnssFix) {
        val accuracy = fix.horizontalAccuracyM
        if (
            fix.elapsedNs < 0 ||
            !fix.latitude.isFinite() || fix.latitude !in -90.0..90.0 ||
            !fix.longitude.isFinite() || fix.longitude !in -180.0..180.0 ||
            accuracy == null || !accuracy.isFinite() || accuracy <= 0.0 || accuracy > MAX_ACCURACY_M
        ) {
            rejectedFixes++
            if (previous != null) gaps++
            previous = null
            anchor = null
            previousAltitude = null
            altitudeAnchor = null
            return
        }

        validFixes++
        val speed = fix.speedMps
        if (speed != null && speed.isFinite() && speed in 0.0..MAX_DERIVED_SPEED_MPS) {
            maximumSpeed = maximumSpeed?.let { maxOf(it, speed) } ?: speed
        }

        val prior = previous
        val start = anchor
        var intervalNs: Long? = null
        if (prior != null && start != null) {
            val delta = fix.elapsedNs - prior.elapsedNs
            val fromAnchor = fix.elapsedNs - start.elapsedNs
            val distance = distanceBetween(start, fix)
            val speedBetween = if (fromAnchor > 0) {
                distance / (fromAnchor / NANOS_PER_SECOND)
            } else {
                Double.POSITIVE_INFINITY
            }
            if (delta <= 0 || delta > MAX_GAP_NS || speedBetween > MAX_DERIVED_SPEED_MPS) {
                gaps++
                anchor = fix
            } else {
                hasValidInterval = true
                coveredDurationNs += delta
                intervalNs = delta
                val previousStopped = classifiedStopped(prior)
                val currentStopped = classifiedStopped(fix)
                if (previousStopped != null && previousStopped == currentStopped) {
                    speedCoveredDurationNs += delta
                    if (previousStopped) {
                        stoppedDurationNs += delta
                    }
                }
                if (distance > start.horizontalAccuracyM!! + accuracy) {
                    distanceM += distance
                    anchor = fix
                }
            }
        } else {
            anchor = fix
        }
        addAltitude(fix, intervalNs)
        previous = fix
    }

    fun summary(): GnssSummary = GnssSummary(
        distanceM = if (hasValidInterval) distanceM else null,
        coveredDurationMs = coveredDurationNs / 1_000_000L,
        maxProviderSpeedMps = maximumSpeed,
        meanCoveredSpeedMps = if (hasValidInterval) distanceM / (coveredDurationNs / NANOS_PER_SECOND) else null,
        stoppedDurationMs = if (speedCoveredDurationNs > 0) stoppedDurationNs / 1_000_000L else null,
        speedCoveredDurationMs = speedCoveredDurationNs / 1_000_000L,
        ascentM = if (altitudeCoveredDurationNs > 0) ascentM else null,
        descentM = if (altitudeCoveredDurationNs > 0) descentM else null,
        altitudeCoveredDurationMs = altitudeCoveredDurationNs / 1_000_000L,
        validFixes = validFixes,
        rejectedFixes = rejectedFixes,
        gaps = gaps,
    )

    private fun addAltitude(fix: GnssFix, intervalNs: Long?) {
        val altitude = fix.altitudeM
        val accuracy = fix.verticalAccuracyM
        if (altitude == null || !altitude.isFinite() || altitude !in -12_000.0..100_000.0 ||
            accuracy == null || !accuracy.isFinite() || accuracy <= 0.0 || accuracy > MAX_ACCURACY_M
        ) {
            previousAltitude = null
            altitudeAnchor = null
            return
        }
        val prior = previousAltitude
        val start = altitudeAnchor
        if (intervalNs == null || prior == null || start == null ||
            kotlin.math.abs(altitude - prior.altitudeM!!) / (intervalNs / NANOS_PER_SECOND) > MAX_VERTICAL_SPEED_MPS
        ) {
            altitudeAnchor = fix
        } else {
            altitudeCoveredDurationNs += intervalNs
            val difference = altitude - start.altitudeM!!
            if (kotlin.math.abs(difference) > accuracy + start.verticalAccuracyM!!) {
                if (difference > 0) ascentM += difference else descentM -= difference
                altitudeAnchor = fix
            }
        }
        previousAltitude = fix
    }

    private fun classifiedStopped(fix: GnssFix): Boolean? {
        val speed = fix.speedMps ?: return null
        val accuracy = fix.speedAccuracyMps ?: return null
        if (!speed.isFinite() || speed !in 0.0..MAX_DERIVED_SPEED_MPS ||
            !accuracy.isFinite() || accuracy < 0.0
        ) return null
        return when {
            speed + accuracy <= STOPPED_SPEED_MPS -> true
            speed - accuracy > STOPPED_SPEED_MPS -> false
            else -> null
        }
    }

    private fun distanceBetween(first: GnssFix, second: GnssFix): Double {
        val latitude1 = Math.toRadians(first.latitude)
        val latitude2 = Math.toRadians(second.latitude)
        val latitudeDelta = latitude2 - latitude1
        val longitudeDelta = Math.toRadians(second.longitude - first.longitude)
        val h = sin(latitudeDelta / 2) * sin(latitudeDelta / 2) +
            cos(latitude1) * cos(latitude2) * sin(longitudeDelta / 2) * sin(longitudeDelta / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(min(1.0, h)))
    }

    companion object {
        private const val EARTH_RADIUS_M = 6_371_000.0
        private const val NANOS_PER_SECOND = 1_000_000_000.0
        private const val MAX_ACCURACY_M = 50.0
        private const val MAX_GAP_NS = 15_000_000_000L
        private const val MAX_DERIVED_SPEED_MPS = 100.0
        private const val STOPPED_SPEED_MPS = 0.5
        private const val MAX_VERTICAL_SPEED_MPS = 100.0
    }
}

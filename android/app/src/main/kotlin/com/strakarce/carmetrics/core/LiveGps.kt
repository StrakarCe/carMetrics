package com.strakarce.carmetrics.core

fun liveGpsSpeedMps(speedMps: Double?, accuracyM: Double?, fixNs: Long, nowNs: Long): Double? {
    if (fixNs < 0 || nowNs < fixNs || nowNs - fixNs > 5_000_000_000L ||
        speedMps == null || !speedMps.isFinite() || speedMps !in 0.0..100.0 ||
        accuracyM == null || !accuracyM.isFinite() || accuracyM <= 0.0 || accuracyM > 50.0
    ) return null
    return speedMps
}

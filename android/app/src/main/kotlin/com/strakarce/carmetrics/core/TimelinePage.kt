package com.strakarce.carmetrics.core

data class TimelineCursor(val elapsedNs: Long, val source: Int, val id: Long)

data class TimelineRecord(
    val cursor: TimelineCursor,
    val sensorKey: String?,
    val sensorType: Int?,
    val x: Double?,
    val y: Double?,
    val z: Double?,
    val latitude: Double?,
    val longitude: Double?,
    val speedMps: Double?,
    val accuracy: Double?,
)

data class TimelinePage(val rows: List<TimelineRecord>, val hasMore: Boolean)

object TimelinePages {
    fun merge(sensorRows: List<TimelineRecord>, gpsRows: List<TimelineRecord>, limit: Int): TimelinePage {
        require(limit > 0)
        val ordered = (sensorRows + gpsRows).sortedWith(
            compareBy<TimelineRecord> { it.cursor.elapsedNs }
                .thenBy { it.cursor.source }
                .thenBy { it.cursor.id },
        )
        return TimelinePage(ordered.take(limit), ordered.size > limit)
    }
}

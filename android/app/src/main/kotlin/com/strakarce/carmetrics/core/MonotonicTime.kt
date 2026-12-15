package com.strakarce.carmetrics.core

fun elapsedDurationMs(startNs: Long?, nowNs: Long): Long? {
    if (startNs == null || startNs < 0 || nowNs < startNs) return null
    return (nowNs - startNs) / 1_000_000L
}

package com.strakarce.carmetrics

import android.content.Context
import android.os.BatteryManager
import android.os.StatFs

fun batteryPercent(context: Context): Int? {
    val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
    return manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
}

data class StorageStatus(val availableBytes: Long?, val error: String?) {
    val isLow: Boolean get() = availableBytes != null && availableBytes < WARNING_BYTES

    companion object {
        const val WARNING_BYTES = 256L * 1024 * 1024
    }
}

fun storageStatus(context: Context): StorageStatus = try {
    StorageStatus(StatFs(context.filesDir.absolutePath).availableBytes, null)
} catch (error: IllegalArgumentException) {
    StorageStatus(null, "Storage status unavailable: ${error.message ?: "filesystem error"}")
}

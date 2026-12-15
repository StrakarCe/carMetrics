package com.strakarce.carmetrics.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

object RawValuesCodec {
    fun encode(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun decode(encoded: ByteArray): FloatArray {
        require(encoded.size % Float.SIZE_BYTES == 0) { "Invalid sensor vector byte length." }
        val buffer = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(encoded.size / Float.SIZE_BYTES) { buffer.float }
    }
}

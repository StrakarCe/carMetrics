package com.strakarce.carmetrics.core

internal class IngestionGate {
    @Volatile
    var isOpen: Boolean = false
        private set

    @Synchronized
    fun open() {
        check(!isOpen)
        isOpen = true
    }

    @Synchronized
    fun close(): Boolean {
        val wasOpen = isOpen
        isOpen = false
        return wasOpen
    }

    @Synchronized
    fun runIfOpen(action: () -> Unit) {
        if (isOpen) action()
    }
}

package com.menupro.mesadigital.ui.cashier

/**
 * Collects keystrokes emitted by USB/Bluetooth HID barcode scanners (such as Newland)
 * or a physical keyboard in the Android emulator without requiring a focused text field.
 */
class HardwareBarcodeBuffer(
    private val timeoutMs: Long = 1200L,
    private val minLength: Int = 3,
    private val maxLength: Int = 64
) {
    private val buffer = StringBuilder()
    private var lastEventTimeMs: Long = 0L

    fun onChar(ch: Char, nowMs: Long): Boolean {
        if (ch.code < 32 || ch.isISOControl()) return false
        if (lastEventTimeMs > 0L && (nowMs - lastEventTimeMs) > timeoutMs) {
            buffer.clear()
        }
        if (buffer.length >= maxLength) return false
        buffer.append(ch)
        lastEventTimeMs = nowMs
        return true
    }

    fun onEnter(nowMs: Long): String? {
        if (buffer.isEmpty()) return null
        if (lastEventTimeMs > 0L && (nowMs - lastEventTimeMs) > timeoutMs) {
            clear()
            return null
        }
        val code = buffer.toString().trim()
        clear()
        return code.takeIf { it.length >= minLength }
    }

    fun clear() {
        buffer.clear()
        lastEventTimeMs = 0L
    }
}


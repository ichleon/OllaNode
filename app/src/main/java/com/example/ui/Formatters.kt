package com.example.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx >= 2) "%.2f %s".format(Locale.GERMANY, value, units[idx])
    else "%.0f %s".format(Locale.GERMANY, value, units[idx])
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return when {
        h > 0 -> "${h}h ${m}m ${s}s"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

fun formatClock(timestampMs: Long): String {
    return SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date(timestampMs))
}

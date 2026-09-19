package com.example.storagelens.util

import java.text.DateFormat
import java.util.Date
import kotlin.math.ln
import kotlin.math.pow

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    val exponent = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(1, units.size)
    val value = bytes / 1024.0.pow(exponent.toDouble())
    return when {
        value >= 100 -> "%.0f %s".format(value, units[exponent - 1])
        value >= 10 -> "%.1f %s".format(value, units[exponent - 1])
        else -> "%.2f %s".format(value, units[exponent - 1])
    }
}

fun formatDate(epochMillis: Long): String =
    if (epochMillis <= 0L) "Never / unknown"
    else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMillis))

fun daysAgo(epochMillis: Long, now: Long = System.currentTimeMillis()): Long =
    if (epochMillis <= 0L) Long.MAX_VALUE
    else ((now - epochMillis).coerceAtLeast(0L) / 86_400_000L)

package com.smolkat.osrsmoneymaker.core

import kotlin.math.abs
import kotlin.math.roundToLong

object Formatters {
    fun formatGp(value: Long, showPlus: Boolean = false, suffix: String = ""): String {
        val sign = when {
            value < 0 -> "-"
            showPlus && value > 0 -> "+"
            else -> ""
        }
        val absVal = abs(value)
        val body = when {
            absVal >= 1_000_000_000L -> {
                val b = absVal / 1_000_000_000.0
                String.format(java.util.Locale.US, "%.2fb", b)
            }
            absVal >= 100_000_000L -> {
                val m = absVal / 1_000_000.0
                String.format(java.util.Locale.US, "%.1fm", m)
            }
            absVal >= 1_000_000L -> {
                val m = absVal / 1_000_000.0
                String.format(java.util.Locale.US, "%.2fm", m)
            }
            absVal >= 10_000L -> {
                val k = absVal / 1_000.0
                if (absVal >= 100_000L) {
                    String.format(java.util.Locale.US, "%.0fk", k)
                } else {
                    String.format(java.util.Locale.US, "%.1fk", k)
                }
            }
            else -> String.format(java.util.Locale.US, "%,d", absVal)
        }
        return "$sign$body$suffix"
    }

    fun formatGpExact(value: Long): String {
        return String.format(java.util.Locale.US, "%,d gp", value)
    }

    fun formatXp(xpPerHour: Long): String {
        if (xpPerHour <= 0L) return "0 xp/hr"
        return "${formatGp(xpPerHour)} xp/hr"
    }

    fun formatQty(qty: Double): String {
        if (qty <= 0.0) return "0"
        return when {
            abs(qty - qty.roundToLong().toDouble()) < 0.005 && qty >= 1.0 -> {
                String.format(java.util.Locale.US, "%,d", qty.roundToLong())
            }
            qty >= 100.0 -> String.format(java.util.Locale.US, "%,.0f", qty)
            qty >= 10.0 -> String.format(java.util.Locale.US, "%.1f", qty)
            qty >= 1.0 -> String.format(java.util.Locale.US, "%.2f", qty)
            qty >= 0.01 -> String.format(java.util.Locale.US, "%.3f", qty)
            else -> String.format(java.util.Locale.US, "%.4f", qty)
        }
    }

    fun formatDurationMinutes(minutes: Double): String {
        if (minutes <= 0.0) return "—"
        val totalSec = (minutes * 60.0).roundToLong()
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 && s > 0 -> "${m}m ${s}s"
            m > 0 -> "${m}m"
            else -> "${s}s"
        }
    }

    fun formatCooldownHours(hours: Double): String {
        if (hours <= 0.0) return "One-time"
        return when {
            hours >= 24.0 && abs(hours % 24.0) < 0.01 -> {
                val d = (hours / 24.0).roundToLong()
                if (d == 1L) "Daily" else "Every ${d}d"
            }
            hours >= 1.0 && abs(hours % 1.0) < 0.01 -> "Every ${hours.roundToLong()}h"
            hours >= 1.0 -> String.format(java.util.Locale.US, "Every %.1fh", hours)
            else -> "Every ${(hours * 60.0).roundToLong()}m"
        }
    }

    fun formatRelativeAge(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (epochMillis <= 0L) return "Offline cache"
        val sec = ((nowMillis - epochMillis) / 1000L).coerceAtLeast(0L)
        return when {
            sec < 60L -> "Just now"
            sec < 3600L -> "${sec / 60L}m ago"
            sec < 86_400L -> "${sec / 3600L}h ago"
            else -> "${sec / 86_400L}d ago"
        }
    }

    fun formatCountdownMillis(remainingMillis: Long): String {
        if (remainingMillis <= 0L) return "Ready now!"
        val totalSec = remainingMillis / 1000L
        val d = totalSec / 86_400L
        val h = (totalSec % 86_400L) / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return when {
            d > 0 -> "${d}d ${h}h left"
            h > 0 -> "${h}h ${m}m left"
            m > 0 -> "${m}m ${s}s left"
            else -> "${s}s left"
        }
    }

    fun formatPercent(pct: Double): String {
        if (!pct.isFinite()) return "—"
        return when {
            abs(pct) >= 1000 -> "${formatGp(pct.roundToLong())}%"
            else -> String.format(java.util.Locale.US, "%.1f%%", pct)
        }
    }
}

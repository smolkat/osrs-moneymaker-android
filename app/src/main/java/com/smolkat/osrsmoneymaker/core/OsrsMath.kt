package com.smolkat.osrsmoneymaker.core

import java.util.Calendar
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

object OsrsMath {
    const val BOND_ITEM_ID = 13190
    const val COINS_ITEM_ID = 995
    const val BOND_DURATION_DAYS = 14
    const val FOUR_HOURS_MS = 4L * 3600L * 1000L
    const val GE_TAX_RATE = 0.02
    const val GE_TAX_MIN_PRICE = 50L
    const val GE_TAX_CAP = 5_000_000L

    /**
     * Exact OSRS Grand Exchange seller tax:
     * - 2% floored per item sold
     * - Exempt if unit price < 50 gp
     * - Exempt for Coins (995), Old School Bond (13190), and Wiki tax-exempt item list
     * - Capped at 5,000,000 gp per item (sell >= 250M)
     */
    fun geTaxPerUnit(sellPrice: Long, itemId: Int = -1, taxExempt: Boolean = false): Long {
        if (taxExempt || sellPrice < GE_TAX_MIN_PRICE) return 0L
        if (itemId == COINS_ITEM_ID || itemId == BOND_ITEM_ID || itemId in BondCatalog.TAX_EXEMPT_IDS) return 0L
        val raw = floor(sellPrice * GE_TAX_RATE).toLong()
        return raw.coerceIn(0L, GE_TAX_CAP)
    }

    fun netSalePerUnit(sellPrice: Long, itemId: Int = -1, taxExempt: Boolean = false): Long {
        return (sellPrice - geTaxPerUnit(sellPrice, itemId, taxExempt)).coerceAtLeast(0L)
    }

    fun breakEvenSell(buyPrice: Long, itemId: Int = -1, taxExempt: Boolean = false): Long {
        if (buyPrice <= 0L) return 0L
        if (taxExempt || itemId == COINS_ITEM_ID || itemId == BOND_ITEM_ID || itemId in BondCatalog.TAX_EXEMPT_IDS) return buyPrice
        if (buyPrice < GE_TAX_MIN_PRICE) return buyPrice
        var s = (buyPrice / (1.0 - GE_TAX_RATE)).toLong().coerceAtLeast(buyPrice)
        while (s > buyPrice && netSalePerUnit(s - 1L, itemId, false) >= buyPrice) s--
        while (netSalePerUnit(s, itemId, false) < buyPrice) s++
        return s
    }

    fun resolveBuyPrice(
        latest: ItemPriceQuote?,
        avg1h: ItemPriceQuote?,
        mode: PriceMode,
        fallback: Long,
        itemId: Int = -1
    ): Long {
        if (itemId == COINS_ITEM_ID) return 1L
        if (itemId <= 0 && itemId != -1) return fallback.coerceAtLeast(0L)
        val raw = when (mode) {
            PriceMode.INSTANT -> firstPositive(
                latest?.high, avg1h?.high, latest?.avg24hHigh, latest?.low, fallback
            )
            PriceMode.MID -> firstPositive(
                latest?.mid, avg1h?.mid, latest?.avg24hHigh, fallback
            )
            PriceMode.AVG_1H -> firstPositive(
                avg1h?.high, latest?.high, avg1h?.low, latest?.avg24hHigh, fallback
            )
            PriceMode.OPTIMISTIC -> firstPositive(
                latest?.low, avg1h?.low, latest?.avg24hLow, latest?.high, fallback
            )
        }
        return raw.coerceAtLeast(0L)
    }

    fun resolveSellPrice(
        latest: ItemPriceQuote?,
        avg1h: ItemPriceQuote?,
        mode: PriceMode,
        fallback: Long,
        itemId: Int = -1
    ): Long {
        if (itemId == COINS_ITEM_ID) return 1L
        if (itemId <= 0 && itemId != -1) return fallback.coerceAtLeast(0L)
        val raw = when (mode) {
            PriceMode.INSTANT -> firstPositive(
                latest?.low, avg1h?.low, latest?.avg24hLow, latest?.high, fallback
            )
            PriceMode.MID -> firstPositive(
                latest?.mid, avg1h?.mid, latest?.avg24hLow, fallback
            )
            PriceMode.AVG_1H -> firstPositive(
                avg1h?.low, latest?.low, avg1h?.high, latest?.avg24hLow, fallback
            )
            PriceMode.OPTIMISTIC -> firstPositive(
                latest?.high, avg1h?.high, latest?.avg24hHigh, latest?.low, fallback
            )
        }
        return raw.coerceAtLeast(0L)
    }

    private fun firstPositive(vararg values: Long?): Long =
        values.firstOrNull { it != null && it > 0L } ?: 0L

    /** Parses OSRS GP shorthand such as "11.5m", "750k", "1.2b", "10,500,000". */
    fun parseGp(raw: String): Long? {
        val cleaned = raw.trim().lowercase(Locale.US)
            .replace(",", "")
            .replace("gp", "")
            .replace(" ", "")
        if (cleaned.isEmpty()) return null
        val mult = when {
            cleaned.endsWith("b") -> 1_000_000_000.0
            cleaned.endsWith("m") -> 1_000_000.0
            cleaned.endsWith("k") -> 1_000.0
            else -> 1.0
        }
        val numPart = if (mult > 1.0) cleaned.dropLast(1) else cleaned
        val v = numPart.toDoubleOrNull() ?: return null
        if (!v.isFinite() || v < 0.0) return null
        return (v * mult).roundToLong()
    }

    fun formatTimerMmSs(ms: Long): String {
        val totalSec = ((ms.coerceAtLeast(0L)) + 999L) / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val wrapped = ((minuteOfDay % 1440) + 1440) % 1440
        val h = wrapped / 60
        val m = wrapped % 60
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun currentDateKey(nowMs: Long = System.currentTimeMillis()): String {
        val c = Calendar.getInstance().apply { timeInMillis = nowMs }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            c.get(Calendar.YEAR),
            c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun minuteOfDay(wallMs: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = wallMs }
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    fun isMinuteQuiet(minuteOfDay: Int, settings: WellnessSettings): Boolean {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        val awake = isInRange(m, settings.wakeStartMinutes, settings.wakeEndMinutes)
        if (!awake) return true
        if (settings.focusBlockEnabled && isInRange(m, settings.focusStartMinutes, settings.focusEndMinutes)) {
            return true
        }
        return false
    }

    fun isInRange(minute: Int, start: Int, end: Int): Boolean {
        val m = ((minute % 1440) + 1440) % 1440
        val s = ((start % 1440) + 1440) % 1440
        val e = ((end % 1440) + 1440) % 1440
        return if (s <= e) m in s until e else (m >= s || m < e)
    }

    /**
     * Delays notification timestamps out of sleep or work/study focus hours so reminders
     * never wake you up or interrupt real life for an OSRS farm run.
     */
    fun clampNotificationTime(targetWallMs: Long, settings: WellnessSettings): Long {
        if (!settings.quietNotifications) return targetWallMs
        var t = targetWallMs
        val cal = Calendar.getInstance()
        repeat(4) {
            cal.timeInMillis = t
            val mod = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            if (!isMinuteQuiet(mod, settings)) return t

            val awake = isInRange(mod, settings.wakeStartMinutes, settings.wakeEndMinutes)
            val nextTargetMod = if (!awake) settings.wakeStartMinutes else settings.focusEndMinutes
            val addMinutes = if (nextTargetMod > mod) {
                nextTargetMod - mod
            } else {
                (1440 - mod) + nextTargetMod
            }
            t += addMinutes.coerceAtLeast(1) * 60_000L
            cal.timeInMillis = t
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            t = cal.timeInMillis
        }
        return t
    }
}

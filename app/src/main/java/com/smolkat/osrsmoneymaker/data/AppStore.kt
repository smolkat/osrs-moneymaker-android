package com.smolkat.osrsmoneymaker.data

import android.content.Context
import com.smolkat.osrsmoneymaker.core.AccentPalette
import com.smolkat.osrsmoneymaker.core.AppSettings
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.PlayerProfile
import com.smolkat.osrsmoneymaker.core.PriceMode
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class AppStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("osrs_mmg_prefs", Context.MODE_PRIVATE)
    private val latestCacheFile = File(context.filesDir, "ge_latest.json")
    private val avg1hCacheFile = File(context.filesDir, "ge_1h.json")

    fun loadProfile(): PlayerProfile {
        val rsn = prefs.getString("rsn", "") ?: ""
        val isMember = prefs.getBoolean("is_member", true)
        val reqRec = prefs.getBoolean("require_rec", false)
        val effort = prefs.getString("comfort_effort", EffortLevel.MODERATE.name)
            ?.let { runCatching { EffortLevel.valueOf(it) }.getOrNull() }
            ?: EffortLevel.MODERATE

        val levelsMap = HashMap<Skill, Int>(Skill.entries.size)
        val levelsJson = prefs.getString("levels_json", null)
        val parsed = if (!levelsJson.isNullOrBlank()) {
            runCatching { JSONObject(levelsJson) }.getOrNull()
        } else null

        for (sk in Skill.entries) {
            val defaultLvl = if (sk == Skill.HITPOINTS) 10 else 1
            levelsMap[sk] = parsed?.optInt(sk.name, defaultLvl)?.coerceIn(1, 99) ?: defaultLvl
        }

        return PlayerProfile(
            rsn = rsn,
            levels = levelsMap,
            isMember = isMember,
            comfortEffort = effort,
            requireRecommended = reqRec
        )
    }

    fun saveProfile(profile: PlayerProfile) {
        val obj = JSONObject()
        for (sk in Skill.entries) {
            obj.put(sk.name, profile.levelOf(sk))
        }
        prefs.edit()
            .putString("rsn", profile.rsn)
            .putBoolean("is_member", profile.isMember)
            .putBoolean("require_rec", profile.requireRecommended)
            .putString("comfort_effort", profile.comfortEffort.name)
            .putString("levels_json", obj.toString())
            .apply()
    }

    fun loadSettings(): AppSettings {
        val pm = prefs.getString("price_mode", PriceMode.MID.name)
            ?.let { runCatching { PriceMode.valueOf(it) }.getOrNull() } ?: PriceMode.MID
        val tax = prefs.getBoolean("apply_tax", true)
        val tm = prefs.getString("theme_mode", ThemeMode.DARK.name)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK
        val ac = prefs.getString("accent", AccentPalette.GOLD.name)
            ?.let { runCatching { AccentPalette.valueOf(it) }.getOrNull() } ?: AccentPalette.GOLD
        return AppSettings(pm, tax, tm, ac)
    }

    fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putString("price_mode", s.priceMode.name)
            .putBoolean("apply_tax", s.applyGeTax)
            .putString("theme_mode", s.themeMode.name)
            .putString("accent", s.accent.name)
            .apply()
    }

    fun loadFavorites(): Set<String> {
        val raw = prefs.getString("favorites_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        val set = HashSet<String>(arr.length())
        for (i in 0 until arr.length()) {
            val id = arr.optString(i)
            if (id.isNotEmpty()) set.add(id)
        }
        return set
    }

    fun saveFavorites(favs: Set<String>) {
        val arr = JSONArray()
        favs.forEach { arr.put(it) }
        prefs.edit().putString("favorites_json", arr.toString()).apply()
    }

    fun loadCustomKph(): Map<String, Double> {
        val raw = prefs.getString("custom_kph_json", "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val map = HashMap<String, Double>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optDouble(k, 0.0)
            if (v > 0.0) map[k] = v
        }
        return map
    }

    fun saveCustomKph(map: Map<String, Double>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("custom_kph_json", obj.toString()).apply()
    }

    fun loadRecurringDone(): Map<String, Long> {
        val raw = prefs.getString("recurring_done_json", "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val map = HashMap<String, Long>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optLong(k, 0L)
            if (v > 0L) map[k] = v
        }
        return map
    }

    fun saveRecurringDone(map: Map<String, Long>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("recurring_done_json", obj.toString()).apply()
    }

    fun savePriceCache(rawLatest: String, rawAvg1h: String, fetchedAt: Long) {
        runCatching {
            if (rawLatest.isNotEmpty()) latestCacheFile.writeText(rawLatest)
            if (rawAvg1h.isNotEmpty()) avg1hCacheFile.writeText(rawAvg1h)
            prefs.edit().putLong("prices_updated_at", fetchedAt).apply()
        }
    }

    fun loadPriceCacheUpdatedAt(): Long = prefs.getLong("prices_updated_at", 0L)

    fun loadCachedLatest(): Map<Int, ItemPriceQuote> {
        return runCatching {
            if (latestCacheFile.exists()) LivePriceClient.parseLatest(latestCacheFile.readText())
            else emptyMap()
        }.getOrDefault(emptyMap())
    }

    fun loadCachedAvg1h(): Map<Int, ItemPriceQuote> {
        return runCatching {
            if (avg1hCacheFile.exists()) LivePriceClient.parseAvg1h(avg1hCacheFile.readText())
            else emptyMap()
        }.getOrDefault(emptyMap())
    }
}

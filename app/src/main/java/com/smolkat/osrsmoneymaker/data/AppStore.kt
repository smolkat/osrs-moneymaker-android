package com.smolkat.osrsmoneymaker.data

import android.content.Context
import com.smolkat.osrsmoneymaker.core.AccentPalette
import com.smolkat.osrsmoneymaker.core.ActiveTimerSession
import com.smolkat.osrsmoneymaker.core.AppSettings
import com.smolkat.osrsmoneymaker.core.BondState
import com.smolkat.osrsmoneymaker.core.DailyStats
import com.smolkat.osrsmoneymaker.core.DiaryTier
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.LedgerEntry
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.PlayerProfile
import com.smolkat.osrsmoneymaker.core.PriceMode
import com.smolkat.osrsmoneymaker.core.PricePoint
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.ThemeMode
import com.smolkat.osrsmoneymaker.core.WellnessSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class AppStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("osrs_mmg_prefs", Context.MODE_PRIVATE)
    private val latestCacheFile = File(context.filesDir, "ge_latest.json")
    private val avg1hCacheFile = File(context.filesDir, "ge_1h.json")
    private val avg6hCacheFile = File(context.filesDir, "ge_6h.json")
    private val avg24hCacheFile = File(context.filesDir, "ge_24h.json")
    private val bondTsCacheFile = File(context.filesDir, "ge_bond_ts.json")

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
        val raw = prefs.getString("favorites_json", null)
        if (raw == null) {
            return setOf("best_herb_run", "best_birdhouse", "zaff_battlestaves")
        }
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

    fun loadRecurringDone(): Map<String, Long> = loadLongMap("recurring_done_json")

    fun saveRecurringDone(map: Map<String, Long>) = saveLongMap("recurring_done_json", map)

    fun loadCuratedCooldownEnds(): Map<String, Long> = loadLongMap("bonder_cooldown_ends_json")

    fun saveCuratedCooldownEnds(map: Map<String, Long>) = saveLongMap("bonder_cooldown_ends_json", map)

    private fun loadLongMap(key: String): Map<String, Long> {
        val raw = prefs.getString(key, "{}") ?: "{}"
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

    private fun saveLongMap(key: String, map: Map<String, Long>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    fun loadBondState(): BondState {
        val raw = prefs.getString("bond_state_json", null) ?: return BondState()
        return runCatching {
            val o = JSONObject(raw)
            val limits = HashMap<Int, Long>()
            val lmObj = o.optJSONObject("limits")
            if (lmObj != null) {
                val keys = lmObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toIntOrNull() ?: continue
                    limits[id] = lmObj.optLong(k, 0L)
                }
            }
            val rates = HashMap<String, Double>()
            val rObj = o.optJSONObject("rates")
            if (rObj != null) {
                val keys = rObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = rObj.optDouble(k, 1.0)
                    if (v.isFinite() && v in 0.1..5.0) rates[k] = v
                }
            }
            val durations = HashMap<String, Double>()
            val dObj = o.optJSONObject("durations")
            if (dObj != null) {
                val keys = dObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = dObj.optDouble(k, 0.0)
                    if (v.isFinite() && v in 0.25..120.0) durations[k] = v
                }
            }
            val wObj = o.optJSONObject("wellness") ?: JSONObject()
            val wellness = WellnessSettings(
                dailyCapMinutes = wObj.optInt("dailyCapMinutes", 20).coerceIn(5, 120),
                restDaysPerWeek = wObj.optInt("restDaysPerWeek", 2).coerceIn(0, 4),
                wakeStartMinutes = wObj.optInt("wakeStartMinutes", 8 * 60),
                wakeEndMinutes = wObj.optInt("wakeEndMinutes", 22 * 60 + 30),
                focusBlockEnabled = wObj.optBoolean("focusBlockEnabled", false),
                focusStartMinutes = wObj.optInt("focusStartMinutes", 9 * 60),
                focusEndMinutes = wObj.optInt("focusEndMinutes", 17 * 60),
                quietNotifications = wObj.optBoolean("quietNotifications", true),
                eyeBreakTips = wObj.optBoolean("eyeBreakTips", true)
            )
            BondState(
                varrockDiary = DiaryTier.entries.firstOrNull { it.name == o.optString("varrockDiary") } ?: DiaryTier.MEDIUM,
                herbPatches = o.optInt("herbPatches", 7).coerceIn(4, 10),
                miscellaniaUnlocked = o.optBoolean("miscellaniaUnlocked", true),
                nmzHerbBoxesUnlocked = o.optBoolean("nmzHerbBoxesUnlocked", false),
                vaultGp = o.optLong("vaultGp", 0L).coerceAtLeast(0L),
                membershipDaysLeft = o.optInt("membershipDaysLeft", 10).coerceIn(0, 365),
                bondsFunded = o.optInt("bondsFunded", 0).coerceAtLeast(0),
                passiveFlipGpPerDay = o.optLong("passiveFlipGpPerDay", 200_000L).coerceAtLeast(0L),
                flipCapitalGp = o.optLong("flipCapitalGp", 5_000_000L).coerceAtLeast(100_000L),
                bondBuyAlertGp = o.optLong("bondBuyAlertGp", 0L).coerceAtLeast(0L),
                balancedStreakDays = o.optInt("balancedStreakDays", 0).coerceAtLeast(0),
                lastBalancedDateKey = o.optString("lastBalancedDateKey", ""),
                includeHourlyInPlan = o.optBoolean("includeHourlyInPlan", true),
                maxAutoPlanEffort = EffortLevel.entries.firstOrNull { it.name == o.optString("maxAutoPlanEffort") } ?: EffortLevel.MODERATE,
                wellness = wellness,
                limitResetsMs = limits,
                methodRateMultipliers = rates,
                methodDurationOverrides = durations
            )
        }.getOrDefault(BondState())
    }

    fun saveBondState(state: BondState) {
        val o = JSONObject()
        o.put("varrockDiary", state.varrockDiary.name)
        o.put("herbPatches", state.herbPatches)
        o.put("miscellaniaUnlocked", state.miscellaniaUnlocked)
        o.put("nmzHerbBoxesUnlocked", state.nmzHerbBoxesUnlocked)
        o.put("vaultGp", state.vaultGp)
        o.put("membershipDaysLeft", state.membershipDaysLeft)
        o.put("bondsFunded", state.bondsFunded)
        o.put("passiveFlipGpPerDay", state.passiveFlipGpPerDay)
        o.put("flipCapitalGp", state.flipCapitalGp)
        o.put("bondBuyAlertGp", state.bondBuyAlertGp)
        o.put("balancedStreakDays", state.balancedStreakDays)
        o.put("lastBalancedDateKey", state.lastBalancedDateKey)
        o.put("includeHourlyInPlan", state.includeHourlyInPlan)
        o.put("maxAutoPlanEffort", state.maxAutoPlanEffort.name)
        val wObj = JSONObject()
        wObj.put("dailyCapMinutes", state.wellness.dailyCapMinutes)
        wObj.put("restDaysPerWeek", state.wellness.restDaysPerWeek)
        wObj.put("wakeStartMinutes", state.wellness.wakeStartMinutes)
        wObj.put("wakeEndMinutes", state.wellness.wakeEndMinutes)
        wObj.put("focusBlockEnabled", state.wellness.focusBlockEnabled)
        wObj.put("focusStartMinutes", state.wellness.focusStartMinutes)
        wObj.put("focusEndMinutes", state.wellness.focusEndMinutes)
        wObj.put("quietNotifications", state.wellness.quietNotifications)
        wObj.put("eyeBreakTips", state.wellness.eyeBreakTips)
        o.put("wellness", wObj)
        val lmObj = JSONObject()
        state.limitResetsMs.forEach { (k, v) -> lmObj.put(k.toString(), v) }
        o.put("limits", lmObj)
        val rObj = JSONObject()
        state.methodRateMultipliers.forEach { (k, v) -> rObj.put(k, v) }
        o.put("rates", rObj)
        val dObj = JSONObject()
        state.methodDurationOverrides.forEach { (k, v) -> dObj.put(k, v) }
        o.put("durations", dObj)
        prefs.edit().putString("bond_state_json", o.toString()).apply()
    }

    fun loadDailyStats(dateKey: String = OsrsMath.currentDateKey()): DailyStats {
        val raw = prefs.getString("daily_stats_json", null) ?: return DailyStats(dateKey)
        return runCatching {
            val o = JSONObject(raw)
            if (o.optString("dateKey") != dateKey) {
                DailyStats(dateKey)
            } else {
                val arr = o.optJSONArray("completed") ?: JSONArray()
                val ids = (0 until arr.length()).map { arr.optString(it) }
                DailyStats(
                    dateKey = dateKey,
                    loggedGp = o.optLong("loggedGp", 0L),
                    loggedPassiveGp = o.optLong("loggedPassiveGp", 0L),
                    loggedMinutes = o.optDouble("loggedMinutes", 0.0),
                    completedRoutineIds = ids,
                    breaksTaken = o.optInt("breaksTaken", 0)
                )
            }
        }.getOrDefault(DailyStats(dateKey))
    }

    fun saveDailyStats(stats: DailyStats) {
        val o = JSONObject()
        o.put("dateKey", stats.dateKey)
        o.put("loggedGp", stats.loggedGp)
        o.put("loggedPassiveGp", stats.loggedPassiveGp)
        o.put("loggedMinutes", stats.loggedMinutes)
        o.put("breaksTaken", stats.breaksTaken)
        val arr = JSONArray()
        stats.completedRoutineIds.forEach { arr.put(it) }
        o.put("completed", arr)
        prefs.edit().putString("daily_stats_json", o.toString()).apply()
    }

    fun loadActiveSession(): ActiveTimerSession? {
        val raw = prefs.getString("active_session_json", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            ActiveTimerSession(
                routineId = o.optString("routineId"),
                title = o.optString("title"),
                startedAtWallMs = o.optLong("startedAtWallMs"),
                durationMs = o.optLong("durationMs"),
                estimatedGp = o.optLong("estimatedGp"),
                cooldownHours = o.optDouble("cooldownHours", 0.0)
            )
        }.getOrNull()
    }

    fun saveActiveSession(session: ActiveTimerSession?) {
        if (session == null) {
            prefs.edit().remove("active_session_json").apply()
            return
        }
        val o = JSONObject()
        o.put("routineId", session.routineId)
        o.put("title", session.title)
        o.put("startedAtWallMs", session.startedAtWallMs)
        o.put("durationMs", session.durationMs)
        o.put("estimatedGp", session.estimatedGp)
        o.put("cooldownHours", session.cooldownHours)
        prefs.edit().putString("active_session_json", o.toString()).apply()
    }

    fun loadLedger(): List<LedgerEntry> {
        val raw = prefs.getString("ledger_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<LedgerEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    LedgerEntry(
                        id = o.optLong("id"),
                        timestampMs = o.optLong("ts"),
                        label = o.optString("label"),
                        gp = o.optLong("gp"),
                        minutes = o.optDouble("min"),
                        isPassive = o.optBoolean("passive")
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    fun saveLedger(entries: List<LedgerEntry>) {
        val arr = JSONArray()
        for (e in entries.take(50)) {
            val o = JSONObject()
            o.put("id", e.id)
            o.put("ts", e.timestampMs)
            o.put("label", e.label)
            o.put("gp", e.gp)
            o.put("min", e.minutes)
            o.put("passive", e.isPassive)
            arr.put(o)
        }
        prefs.edit().putString("ledger_json", arr.toString()).apply()
    }

    fun savePriceCache(snap: LivePriceClient.PriceSnapshot) {
        runCatching {
            if (snap.rawLatestJson.isNotEmpty()) latestCacheFile.writeText(snap.rawLatestJson)
            if (snap.rawAvg1hJson.isNotEmpty()) avg1hCacheFile.writeText(snap.rawAvg1hJson)
            if (snap.rawAvg6hJson.isNotEmpty()) avg6hCacheFile.writeText(snap.rawAvg6hJson)
            if (snap.rawAvg24hJson.isNotEmpty()) avg24hCacheFile.writeText(snap.rawAvg24hJson)
            if (snap.rawBondHistoryJson.isNotEmpty()) bondTsCacheFile.writeText(snap.rawBondHistoryJson)
            prefs.edit().putLong("prices_updated_at", snap.fetchedAtMillis).apply()
        }
    }

    fun loadPriceCacheUpdatedAt(): Long = prefs.getLong("prices_updated_at", 0L)

    fun loadCachedLatest(): Map<Int, ItemPriceQuote> {
        return runCatching {
            if (!latestCacheFile.exists()) return emptyMap()
            val rawLatest = latestCacheFile.readText()
            val raw1h = if (avg1hCacheFile.exists()) avg1hCacheFile.readText() else ""
            val raw6h = if (avg6hCacheFile.exists()) avg6hCacheFile.readText() else ""
            val raw24h = if (avg24hCacheFile.exists()) avg24hCacheFile.readText() else ""
            LivePriceClient.parseLatestMerged(rawLatest, raw1h, raw6h, raw24h)
        }.getOrDefault(emptyMap())
    }

    fun loadCachedAvg1h(): Map<Int, ItemPriceQuote> {
        return runCatching {
            if (avg1hCacheFile.exists()) LivePriceClient.parseAvg1h(avg1hCacheFile.readText())
            else emptyMap()
        }.getOrDefault(emptyMap())
    }

    fun loadCachedBondHistory(): List<PricePoint> {
        return runCatching {
            if (bondTsCacheFile.exists()) LivePriceClient.parseTimeseries(bondTsCacheFile.readText(), 120)
            else emptyList()
        }.getOrDefault(emptyList())
    }
}

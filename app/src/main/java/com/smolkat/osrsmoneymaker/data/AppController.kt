package com.smolkat.osrsmoneymaker.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.smolkat.osrsmoneymaker.MainActivity
import com.smolkat.osrsmoneymaker.R
import com.smolkat.osrsmoneymaker.core.ActiveTimerSession
import com.smolkat.osrsmoneymaker.core.AppSettings
import com.smolkat.osrsmoneymaker.core.BondCatalog
import com.smolkat.osrsmoneymaker.core.BondPlanner
import com.smolkat.osrsmoneymaker.core.BondState
import com.smolkat.osrsmoneymaker.core.BondTimingAnalysis
import com.smolkat.osrsmoneymaker.core.ComputedMethod
import com.smolkat.osrsmoneymaker.core.DailyPlan
import com.smolkat.osrsmoneymaker.core.DailyStats
import com.smolkat.osrsmoneymaker.core.FilterState
import com.smolkat.osrsmoneymaker.core.FlipCandidateEval
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.HerbRankEntry
import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.LedgerEntry
import com.smolkat.osrsmoneymaker.core.MarketAnalyzer
import com.smolkat.osrsmoneymaker.core.MethodFilterEngine
import com.smolkat.osrsmoneymaker.core.MoneyMethod
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.PlayerProfile
import com.smolkat.osrsmoneymaker.core.PricePoint
import com.smolkat.osrsmoneymaker.core.ProfitCalculator
import com.smolkat.osrsmoneymaker.core.RoutineEval
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.UnlockHint
import com.smolkat.osrsmoneymaker.flipper.FlipEngine
import com.smolkat.osrsmoneymaker.receiver.RoutineReminderReceiver
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.math.ceil

class AppController(context: Context) {
    private val appContext = context.applicationContext
    private val store = AppStore(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(2)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile var isLoadingData: Boolean = true
        private set
    @Volatile var isRefreshingPrices: Boolean = false
        private set
    @Volatile var isLookingUpPlayer: Boolean = false
        private set
    @Volatile var lastStatusMessage: String = ""
        private set
    @Volatile var lastErrorMessage: String = ""
        private set

    var methods: List<MoneyMethod> = emptyList()
        private set
    var latestPrices: Map<Int, ItemPriceQuote> = emptyMap()
        private set
    var avg1hPrices: Map<Int, ItemPriceQuote> = emptyMap()
        private set
    var bondHistory: List<PricePoint> = emptyList()
        private set
    var pricesUpdatedAt: Long = 0L
        private set

    var profile: PlayerProfile = store.loadProfile()
        private set
    var settings: AppSettings = store.loadSettings()
        private set
    var filter: FilterState = FilterState()
        private set
    var favorites: Set<String> = store.loadFavorites()
        private set
    var customKph: Map<String, Double> = store.loadCustomKph()
        private set
    var recurringDoneAt: Map<String, Long> = store.loadRecurringDone()
        private set
    var curatedCooldownEnds: Map<String, Long> = store.loadCuratedCooldownEnds()
        private set
    var bondState: BondState = store.loadBondState()
        private set
    var dailyStats: DailyStats = store.loadDailyStats()
        private set
    var activeSession: ActiveTimerSession? = store.loadActiveSession()
        private set
    var ledger: List<LedgerEntry> = store.loadLedger()
        private set

    val flipEngine: FlipEngine by lazy {
        FlipEngine(
            context = appContext,
            onScheduleLimitAlarm = { itemId, itemName, resetAtMs ->
                scheduleQuietAlarm(
                    notifId = 2000 + (itemId and 0x07FF),
                    targetWallMs = resetAtMs,
                    title = "4h Buy Limit Reset",
                    text = "$itemName is ready to flip again on the GE."
                )
            },
            onCancelLimitAlarm = { itemId ->
                cancelAlarm(2000 + (itemId and 0x07FF))
            },
            onFlipCompletedProfit = { label, netProfitGp ->
                logManualProfit(label, netProfitGp, 0.5, isPassive = true)
            },
            onStatusToast = { msg ->
                lastStatusMessage = msg
                notifyListeners()
            }
        )
    }

    private val flipListener: () -> Unit = { notifyListeners() }

    var computedAll: List<ComputedMethod> = emptyList()
        private set
    var filteredList: List<ComputedMethod> = emptyList()
        private set

    private var lastAlertedBondPrice: Long = 0L

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post { listeners.forEach { it() } }
    }

    fun initialize() {
        executor.execute {
            var loadError = ""
            val loadedMethods = try {
                MmgRepository.loadFromAssets(appContext)
            } catch (e: Exception) {
                loadError = "Failed to load guides: ${e.message ?: e.javaClass.simpleName}"
                emptyList()
            }
            val cachedLatest = store.loadCachedLatest()
            val cached1h = store.loadCachedAvg1h()
            val cachedHistory = store.loadCachedBondHistory()
            val cachedTime = store.loadPriceCacheUpdatedAt()

            mainHandler.post {
                methods = loadedMethods
                latestPrices = cachedLatest
                avg1hPrices = cached1h
                bondHistory = cachedHistory
                pricesUpdatedAt = cachedTime
                isLoadingData = false
                if (loadError.isNotEmpty()) lastErrorMessage = loadError
                recompute(notify = true)
                if (cachedLatest.isEmpty() || System.currentTimeMillis() - cachedTime > 120_000L) {
                    refreshLivePrices()
                }
                flipEngine.addListener(flipListener)
                flipEngine.syncIfStale(180_000L)
            }
        }
    }

    fun refreshLivePrices() {
        if (isRefreshingPrices) return
        isRefreshingPrices = true
        lastErrorMessage = ""
        notifyListeners()

        executor.execute {
            try {
                val snap = LivePriceClient.fetchLive()
                store.savePriceCache(snap)
                mainHandler.post {
                    latestPrices = snap.latest
                    if (snap.avg1h.isNotEmpty()) avg1hPrices = snap.avg1h
                    if (snap.bondHistory6h.isNotEmpty()) bondHistory = snap.bondHistory6h
                    pricesUpdatedAt = snap.fetchedAtMillis
                    isRefreshingPrices = false
                    val bondMid = bondAnalysis().midPrice
                    lastStatusMessage = "Synced ${snap.latest.size} items · Bond ${Formatters.formatGp(bondMid)}"
                    checkBondBuyAlert(bondMid)
                    recompute(notify = true)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    isRefreshingPrices = false
                    lastErrorMessage = e.message ?: "Failed to refresh GE prices"
                    notifyListeners()
                }
            }
        }
    }

    private fun checkBondBuyAlert(liveBondMid: Long) {
        val target = bondState.bondBuyAlertGp
        if (target <= 0L || liveBondMid <= 0L || liveBondMid > target) return
        if (liveBondMid == lastAlertedBondPrice) return
        lastAlertedBondPrice = liveBondMid
        lastStatusMessage = "Bond alert! Live ${Formatters.formatGp(liveBondMid)} ≤ target ${Formatters.formatGp(target)}"
        if (OsrsMath.isMinuteQuiet(OsrsMath.minuteOfDay(System.currentTimeMillis()), bondState.wellness) &&
            bondState.wellness.quietNotifications
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appContext.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            RoutineReminderReceiver.ensureChannel(nm)
            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                appContext, 991, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = Notification.Builder(appContext, RoutineReminderReceiver.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_bond)
                .setContentTitle("Old School Bond Buy Alert!")
                .setContentText("Live Bond is ${Formatters.formatGpExact(liveBondMid)} (target ≤ ${Formatters.formatGp(target)}).")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(5991, notif)
        }
    }

    fun lookupHiscores(rsn: String, onDone: (Result<Map<Skill, Int>>) -> Unit) {
        if (isLookingUpPlayer) return
        isLookingUpPlayer = true
        lastErrorMessage = ""
        notifyListeners()

        executor.execute {
            val result = runCatching { HiscoresClient.fetchPlayerLevels(rsn) }
            mainHandler.post {
                isLookingUpPlayer = false
                result.onSuccess { levels ->
                    val merged = HashMap(profile.levels)
                    merged.putAll(levels)
                    profile = profile.copy(rsn = rsn.trim(), levels = merged)
                    store.saveProfile(profile)
                    lastStatusMessage = "Loaded levels for ${rsn.trim()} (Total ${profile.totalLevel})"
                    recompute(notify = true)
                }.onFailure { err ->
                    lastErrorMessage = err.message ?: "Hiscores lookup failed"
                    notifyListeners()
                }
                onDone(result)
            }
        }
    }

    fun updateProfile(newProfile: PlayerProfile) {
        profile = newProfile
        store.saveProfile(profile)
        recompute(notify = true)
    }

    fun setSkillLevel(skill: Skill, level: Int) {
        val next = HashMap(profile.levels)
        next[skill] = level.coerceIn(1, 99)
        updateProfile(profile.copy(levels = next))
    }

    fun applyLevelPreset(uniformLevel: Int) {
        val next = Skill.entries.associateWith { sk ->
            if (sk == Skill.HITPOINTS) uniformLevel.coerceAtLeast(10) else uniformLevel.coerceIn(1, 99)
        }
        updateProfile(profile.copy(levels = next))
    }

    fun updateSettings(newSettings: AppSettings) {
        settings = newSettings
        store.saveSettings(settings)
        recompute(notify = true)
    }

    fun updateBondState(transform: (BondState) -> BondState) {
        bondState = transform(bondState)
        if (bondState.bondBuyAlertGp == 0L) lastAlertedBondPrice = 0L
        store.saveBondState(bondState)
        notifyListeners()
    }

    fun updateFilter(newFilter: FilterState) {
        filter = newFilter
        filteredList = MethodFilterEngine.filterAndSort(computedAll, filter, favorites)
        notifyListeners()
    }

    fun toggleFavorite(methodId: String) {
        val next = HashSet(favorites)
        if (!next.add(methodId)) next.remove(methodId)
        favorites = next
        store.saveFavorites(favorites)
        if (filter.favoritesOnly) {
            filteredList = MethodFilterEngine.filterAndSort(computedAll, filter, favorites)
        }
        notifyListeners()
    }

    fun setCustomKph(methodId: String, kph: Double?) {
        val next = HashMap(customKph)
        if (kph == null || kph <= 0.0) next.remove(methodId) else next[methodId] = kph
        customKph = next
        store.saveCustomKph(customKph)
        recompute(notify = true)
    }

    fun setMethodOverrides(routineId: String, rateMultiplier: Double?, durationMinutes: Double?) {
        val mmg = computedById(routineId)
        if (mmg != null && mmg.method.kind != GuideKind.RECURRING) {
            val nextKph = if (rateMultiplier == null || kotlin.math.abs(rateMultiplier - 1.0) < 0.005) {
                null
            } else {
                (mmg.method.kph * rateMultiplier.coerceIn(0.1, 5.0))
            }
            setCustomKph(routineId, nextKph)
        }
        updateBondState { bs ->
            val rates = bs.methodRateMultipliers.toMutableMap()
            if (rateMultiplier == null || kotlin.math.abs(rateMultiplier - 1.0) < 0.005) {
                rates.remove(routineId)
            } else {
                rates[routineId] = rateMultiplier.coerceIn(0.1, 5.0)
            }
            val durs = bs.methodDurationOverrides.toMutableMap()
            if (durationMinutes == null || durationMinutes <= 0.0) {
                durs.remove(routineId)
            } else {
                durs[routineId] = durationMinutes.coerceIn(0.25, 120.0)
            }
            bs.copy(methodRateMultipliers = rates, methodDurationOverrides = durs)
        }
        lastStatusMessage = "Updated custom rate & session length"
        notifyListeners()
    }

    fun resetMethodOverrides(routineId: String) {
        if (customKph.containsKey(routineId)) setCustomKph(routineId, null)
        updateBondState { bs ->
            bs.copy(
                methodRateMultipliers = bs.methodRateMultipliers - routineId,
                methodDurationOverrides = bs.methodDurationOverrides - routineId
            )
        }
        lastStatusMessage = "Reset method back to Wiki baseline"
        notifyListeners()
    }

    fun markRecurringDone(methodId: String, creditVault: Boolean = true) {
        val now = System.currentTimeMillis()
        val next = HashMap(recurringDoneAt)
        next[methodId] = now
        recurringDoneAt = next
        store.saveRecurringDone(recurringDoneAt)

        val c = computedById(methodId)
        if (c != null) {
            val cdH = c.method.recurrenceHours
            if (cdH > 0.0) {
                scheduleQuietAlarm(
                    notifId = methodId.hashCode() and 0x03FF,
                    targetWallMs = now + (cdH * 3_600_000.0).toLong(),
                    title = "${c.method.title} Ready",
                    text = "Quick ~${Formatters.formatDurationMinutes(c.method.activityMinutes)} run ready when you're free."
                )
            }
            if (creditVault && c.netProfitPerRun > 0L) {
                logCompletion(
                    routineId = null,
                    label = c.method.title,
                    gp = c.netProfitPerRun,
                    minutes = c.method.activityMinutes.coerceAtLeast(0.5),
                    cooldownHours = 0.0,
                    isPassive = false
                )
            }
        }
        notifyListeners()
    }

    fun clearRecurringDone(methodId: String) {
        val next = HashMap(recurringDoneAt)
        next.remove(methodId)
        recurringDoneAt = next
        store.saveRecurringDone(recurringDoneAt)
        cancelAlarm(methodId.hashCode() and 0x03FF)
        notifyListeners()
    }

    fun clearCuratedCooldown(routineId: String) {
        val next = HashMap(curatedCooldownEnds)
        next.remove(routineId)
        curatedCooldownEnds = next
        store.saveCuratedCooldownEnds(curatedCooldownEnds)
        cancelAlarm(routineId.hashCode() and 0x03FF)
        notifyListeners()
    }

    fun resetCustomKphs() {
        customKph = emptyMap()
        store.saveCustomKph(customKph)
        updateBondState { it.copy(methodRateMultipliers = emptyMap(), methodDurationOverrides = emptyMap()) }
        recompute(notify = true)
    }

    fun clearFavorites() {
        favorites = emptySet()
        store.saveFavorites(favorites)
        filteredList = MethodFilterEngine.filterAndSort(computedAll, filter, favorites)
        notifyListeners()
    }

    fun clearLedger() {
        ledger = emptyList()
        store.saveLedger(ledger)
        notifyListeners()
    }

    fun deleteLedgerEntry(entry: LedgerEntry) {
        ledger = ledger.filterNot { it.id == entry.id && it.timestampMs == entry.timestampMs }
        store.saveLedger(ledger)
        bondState = bondState.copy(vaultGp = (bondState.vaultGp - entry.gp).coerceAtLeast(0L))
        store.saveBondState(bondState)
        lastStatusMessage = "Removed ${entry.label} (${Formatters.formatGp(-entry.gp, showPlus = true)} vault)"
        notifyListeners()
    }

    fun clearMessages() {
        lastStatusMessage = ""
        lastErrorMessage = ""
    }

    fun computedById(id: String): ComputedMethod? =
        computedAll.firstOrNull { it.method.id == id }

    // -------------------------------------------------------------------------
    // BONDER COMPUTATIONS & ACTIONS
    // -------------------------------------------------------------------------
    fun bondAnalysis(): BondTimingAnalysis {
        return MarketAnalyzer.analyzeBondTiming(latestPrices[OsrsMath.BOND_ITEM_ID], bondHistory)
    }

    fun curatedRoutines(nowMs: Long = System.currentTimeMillis()): List<RoutineEval> {
        return BondPlanner.evaluateCuratedRoutines(
            latestPrices = latestPrices,
            avg1hPrices = avg1hPrices,
            profile = profile,
            settings = settings,
            bondState = bondState,
            cooldownEndsMs = curatedCooldownEnds,
            favorites = favorites,
            nowMs = nowMs
        )
    }

    fun herbRankings(nowMs: Long = System.currentTimeMillis()): List<HerbRankEntry> {
        return BondPlanner.rankHerbs(
            latestPrices = latestPrices,
            avg1hPrices = avg1hPrices,
            profile = profile,
            settings = settings,
            bondState = bondState,
            cooldownEndsMs = curatedCooldownEnds,
            nowMs = nowMs
        )
    }

    fun flipOpportunities(): List<FlipCandidateEval> {
        return MarketAnalyzer.evaluateFlipCandidates(
            candidates = BondCatalog.FLIP_CANDIDATES,
            latestPrices = latestPrices,
            avg1hPrices = avg1hPrices,
            capitalGp = bondState.flipCapitalGp,
            membersOnlyAllowed = profile.isMember,
            priceMode = settings.priceMode,
            applyGeTax = settings.applyGeTax
        )
    }

    fun dailyPlan(nowMs: Long = System.currentTimeMillis()): DailyPlan {
        ensureTodayRollover()
        val bondPrice = bondAnalysis().midPrice
        val curated = curatedRoutines(nowMs)
        val hourlyPool = computedAll
            .filter { !it.method.obsolete && it.method.kind == GuideKind.HOURLY }
            .map { BondPlanner.wrapMmgAsMicroSession(it, bondState, favorites) }
        return BondPlanner.buildDailyPlan(bondPrice, curated, hourlyPool, profile, bondState, favorites, dailyStats)
    }

    fun closestUnlocks(nowMs: Long = System.currentTimeMillis()): List<UnlockHint> {
        return BondPlanner.findClosestUnlocks(
            latestPrices, avg1hPrices, profile, settings, bondState, curatedCooldownEnds, nowMs
        )
    }

    fun isBondAlertHit(): Boolean {
        val target = bondState.bondBuyAlertGp
        val mid = bondAnalysis().midPrice
        return target > 0L && mid > 0L && mid <= target
    }

    fun startRoutineTimer(ev: RoutineEval) {
        val durationMs = (ev.effectiveActiveMinutes * 60_000.0).toLong().coerceAtLeast(30_000L)
        activeSession = ActiveTimerSession(
            routineId = ev.def.id,
            title = ev.def.shortTitle,
            startedAtWallMs = System.currentTimeMillis(),
            durationMs = durationMs,
            estimatedGp = ev.netProfitGp.coerceAtLeast(0L),
            cooldownHours = ev.def.cooldownHours
        )
        store.saveActiveSession(activeSession)
        lastStatusMessage = "Started ${ev.def.shortTitle} timer"
        notifyListeners()
    }

    fun startMmgMicroSession(c: ComputedMethod, sessionMinutes: Double = 15.0) {
        val hours = sessionMinutes / 60.0
        val estGp = (c.netProfitPerHour.toDouble() * hours).toLong().coerceAtLeast(0L)
        val durationMs = (sessionMinutes * 60_000.0).toLong().coerceAtLeast(30_000L)
        activeSession = ActiveTimerSession(
            routineId = c.method.id,
            title = if (c.method.title.length > 26) c.method.title.take(24) + "…" else c.method.title,
            startedAtWallMs = System.currentTimeMillis(),
            durationMs = durationMs,
            estimatedGp = estGp,
            cooldownHours = if (c.method.kind == GuideKind.RECURRING) c.method.recurrenceHours else 0.0
        )
        store.saveActiveSession(activeSession)
        lastStatusMessage = "Timer started: ${sessionMinutes.toInt()}m session"
        notifyListeners()
    }

    fun cancelActiveSession() {
        activeSession = null
        store.saveActiveSession(null)
        notifyListeners()
    }

    fun completeActiveSession(customGp: Long? = null) {
        val s = activeSession ?: return
        val now = System.currentTimeMillis()
        val elapsedMin = s.elapsedMinutes(now).coerceIn(0.25, 120.0)
        val gp = (customGp ?: s.estimatedGp).coerceAtLeast(0L)
        logCompletion(s.routineId, s.title, gp, elapsedMin, s.cooldownHours, isPassive = false)
        activeSession = null
        store.saveActiveSession(null)
        notifyListeners()
    }

    fun logRoutineNow(ev: RoutineEval, customGp: Long? = null) {
        val gp = (customGp ?: ev.netProfitGp).coerceAtLeast(0L)
        logCompletion(
            routineId = ev.def.id,
            label = ev.def.shortTitle,
            gp = gp,
            minutes = ev.effectiveActiveMinutes,
            cooldownHours = ev.def.cooldownHours,
            isPassive = false
        )
        notifyListeners()
    }

    fun logManualProfit(label: String, gp: Long, minutes: Double, isPassive: Boolean) {
        logCompletion(
            routineId = null,
            label = label,
            gp = gp.coerceAtLeast(0L),
            minutes = minutes.coerceAtLeast(0.0),
            cooldownHours = 0.0,
            isPassive = isPassive
        )
        notifyListeners()
    }

    fun logBreakTaken() {
        ensureTodayRollover()
        dailyStats = dailyStats.copy(breaksTaken = dailyStats.breaksTaken + 1)
        store.saveDailyStats(dailyStats)
        lastStatusMessage = "Break logged! Nice job looking after yourself."
        notifyListeners()
    }

    fun markFlipLimitHit(itemId: Int, itemName: String) {
        val resetAt = System.currentTimeMillis() + OsrsMath.FOUR_HOURS_MS
        val map = bondState.limitResetsMs.toMutableMap()
        map[itemId] = resetAt
        bondState = bondState.copy(limitResetsMs = map)
        store.saveBondState(bondState)
        scheduleQuietAlarm(
            notifId = 1000 + (itemId % 900),
            targetWallMs = resetAt,
            title = "4h Buy Limit Reset",
            text = "$itemName is ready for a quick passive flip."
        )
        lastStatusMessage = "4h limit timer started for $itemName"
        notifyListeners()
    }

    fun clearFlipLimit(itemId: Int) {
        val map = bondState.limitResetsMs.toMutableMap()
        map.remove(itemId)
        bondState = bondState.copy(limitResetsMs = map)
        store.saveBondState(bondState)
        cancelAlarm(1000 + (itemId % 900))
        notifyListeners()
    }

    fun redeemBondFromVault() {
        val price = bondAnalysis().midPrice
        if (bondState.vaultGp < price) {
            lastErrorMessage = "Need ${Formatters.formatGp(price - bondState.vaultGp)} more in Bond Vault"
            notifyListeners()
            return
        }
        bondState = bondState.copy(
            vaultGp = bondState.vaultGp - price,
            membershipDaysLeft = (bondState.membershipDaysLeft + OsrsMath.BOND_DURATION_DAYS).coerceAtMost(365),
            bondsFunded = bondState.bondsFunded + 1
        )
        store.saveBondState(bondState)
        if (!profile.isMember) {
            profile = profile.copy(isMember = true)
            store.saveProfile(profile)
            recompute(notify = false)
        }
        appendLedger("Bond Redeemed (+14d)", -price, 0.0, true)
        lastStatusMessage = "Bond funded! #${bondState.bondsFunded} · ${bondState.membershipDaysLeft}d membership."
        notifyListeners()
    }

    private fun ensureTodayRollover() {
        val today = OsrsMath.currentDateKey()
        if (dailyStats.dateKey != today) {
            dailyStats = DailyStats(today)
            store.saveDailyStats(dailyStats)
        }
    }

    private fun logCompletion(
        routineId: String?,
        label: String,
        gp: Long,
        minutes: Double,
        cooldownHours: Double,
        isPassive: Boolean
    ) {
        ensureTodayRollover()
        val now = System.currentTimeMillis()
        dailyStats = dailyStats.copy(
            loggedGp = dailyStats.loggedGp + if (isPassive) 0L else gp,
            loggedPassiveGp = dailyStats.loggedPassiveGp + if (isPassive) gp else 0L,
            loggedMinutes = dailyStats.loggedMinutes + minutes,
            completedRoutineIds = if (routineId != null) dailyStats.completedRoutineIds + routineId else dailyStats.completedRoutineIds
        )
        store.saveDailyStats(dailyStats)

        if (routineId != null && cooldownHours > 0.0) {
            val endMs = now + (cooldownHours * 3_600_000.0).toLong()
            val nextCd = HashMap(curatedCooldownEnds)
            nextCd[routineId] = endMs
            curatedCooldownEnds = nextCd
            store.saveCuratedCooldownEnds(curatedCooldownEnds)
            scheduleQuietAlarm(
                notifId = routineId.hashCode() and 0x03FF,
                targetWallMs = endMs,
                title = "$label Ready",
                text = "Quick ~${Formatters.formatDurationMinutes(minutes)} routine available whenever you're free."
            )
        }

        val bondPrice = bondAnalysis().midPrice
        val activeDays = (OsrsMath.BOND_DURATION_DAYS - bondState.wellness.restDaysPerWeek.coerceIn(0, 4) * 2).coerceIn(6, 14)
        val adjustedDaily = ceil(bondPrice.toDouble() / activeDays.toDouble()).toLong()
        val activeNeeded = (adjustedDaily - bondState.passiveFlipGpPerDay).coerceAtLeast(0L)
        var streak = bondState.balancedStreakDays
        var lastKey = bondState.lastBalancedDateKey
        val today = dailyStats.dateKey
        if (dailyStats.loggedGp >= activeNeeded && dailyStats.loggedMinutes <= bondState.wellness.dailyCapMinutes + 2.0 && lastKey != today) {
            streak += 1
            lastKey = today
        }

        bondState = bondState.copy(
            vaultGp = (bondState.vaultGp + gp).coerceAtLeast(0L),
            balancedStreakDays = streak,
            lastBalancedDateKey = lastKey
        )
        store.saveBondState(bondState)
        appendLedger(label, gp, minutes, isPassive)
        lastStatusMessage = "Logged +${Formatters.formatGp(gp)} from $label"
    }

    private fun appendLedger(label: String, gp: Long, minutes: Double, isPassive: Boolean) {
        val entry = LedgerEntry(
            id = System.currentTimeMillis(),
            timestampMs = System.currentTimeMillis(),
            label = label,
            gp = gp,
            minutes = minutes,
            isPassive = isPassive
        )
        ledger = listOf(entry) + ledger.take(49)
        store.saveLedger(ledger)
    }

    private fun scheduleQuietAlarm(notifId: Int, targetWallMs: Long, title: String, text: String) {
        val alarmAt = OsrsMath.clampNotificationTime(targetWallMs, bondState.wellness)
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, RoutineReminderReceiver::class.java).apply {
            putExtra(RoutineReminderReceiver.EXTRA_NOTIF_ID, notifId)
            putExtra(RoutineReminderReceiver.EXTRA_TITLE, title)
            putExtra(RoutineReminderReceiver.EXTRA_TEXT, text)
        }
        val pi = PendingIntent.getBroadcast(
            appContext, notifId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarmAt, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarmAt, pi)
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarmAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarmAt, pi)
        }
    }

    private fun cancelAlarm(notifId: Int) {
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, RoutineReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            appContext, notifId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
    }

    private fun recompute(notify: Boolean) {
        val list = methods.map { m ->
            ProfitCalculator.compute(
                method = m,
                profile = profile,
                latestPrices = latestPrices,
                avg1hPrices = avg1hPrices,
                settings = settings,
                customKphOverride = customKph[m.id]
            )
        }
        computedAll = list
        filteredList = MethodFilterEngine.filterAndSort(list, filter, favorites)
        if (notify) notifyListeners()
    }

    fun shutdown() {
        flipEngine.removeListener(flipListener)
        flipEngine.shutdown()
        executor.shutdownNow()
    }
}

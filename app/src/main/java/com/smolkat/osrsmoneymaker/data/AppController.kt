package com.smolkat.osrsmoneymaker.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.smolkat.osrsmoneymaker.core.AppSettings
import com.smolkat.osrsmoneymaker.core.ComputedMethod
import com.smolkat.osrsmoneymaker.core.FilterState
import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.MethodFilterEngine
import com.smolkat.osrsmoneymaker.core.MoneyMethod
import com.smolkat.osrsmoneymaker.core.PlayerProfile
import com.smolkat.osrsmoneymaker.core.ProfitCalculator
import com.smolkat.osrsmoneymaker.core.Skill
import java.util.concurrent.Executors

class AppController(context: Context) {
    private val appContext = context.applicationContext
    private val store = AppStore(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(2)

    private val listeners = LinkedHashSet<() -> Unit>()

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

    var computedAll: List<ComputedMethod> = emptyList()
        private set
    var filteredList: List<ComputedMethod> = emptyList()
        private set

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post {
            listeners.forEach { it() }
        }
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
            val cachedTime = store.loadPriceCacheUpdatedAt()

            mainHandler.post {
                methods = loadedMethods
                latestPrices = cachedLatest
                avg1hPrices = cached1h
                pricesUpdatedAt = cachedTime
                isLoadingData = false
                if (loadError.isNotEmpty()) {
                    lastErrorMessage = loadError
                }
                recompute(notify = true)
                // Always kick off a fresh live price pull if cache is older than 2 minutes or missing
                if (cachedLatest.isEmpty() || System.currentTimeMillis() - cachedTime > 120_000L) {
                    refreshLivePrices()
                }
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
                store.savePriceCache(snap.rawLatestJson, snap.rawAvg1hJson, snap.fetchedAtMillis)
                mainHandler.post {
                    latestPrices = snap.latest
                    if (snap.avg1h.isNotEmpty()) avg1hPrices = snap.avg1h
                    pricesUpdatedAt = snap.fetchedAtMillis
                    isRefreshingPrices = false
                    lastStatusMessage = "Live prices updated (${snap.latest.size} items)"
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

    fun markRecurringDone(methodId: String) {
        val next = HashMap(recurringDoneAt)
        next[methodId] = System.currentTimeMillis()
        recurringDoneAt = next
        store.saveRecurringDone(recurringDoneAt)
        notifyListeners()
    }

    fun clearRecurringDone(methodId: String) {
        val next = HashMap(recurringDoneAt)
        next.remove(methodId)
        recurringDoneAt = next
        store.saveRecurringDone(recurringDoneAt)
        notifyListeners()
    }

    fun resetCustomKphs() {
        customKph = emptyMap()
        store.saveCustomKph(customKph)
        recompute(notify = true)
    }

    fun clearFavorites() {
        favorites = emptySet()
        store.saveFavorites(favorites)
        filteredList = MethodFilterEngine.filterAndSort(computedAll, filter, favorites)
        notifyListeners()
    }

    fun clearMessages() {
        lastStatusMessage = ""
        lastErrorMessage = ""
    }

    fun computedById(id: String): ComputedMethod? =
        computedAll.firstOrNull { it.method.id == id }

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
        executor.shutdownNow()
    }
}

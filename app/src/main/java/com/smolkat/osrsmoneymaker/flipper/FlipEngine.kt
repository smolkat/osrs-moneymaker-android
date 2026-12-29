package com.smolkat.osrsmoneymaker.flipper

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

enum class FlipSyncStatus {
    SNAPSHOT,
    SYNCING,
    LIVE,
    OFFLINE
}

/**
 * Self-contained GE Flipper engine embedded into OSRS MoneyMaker.
 * Shares quiet-hours alarms and Bond Vault logging with AppController via callbacks.
 */
class FlipEngine(
    context: Context,
    private val onScheduleLimitAlarm: (itemId: Int, itemName: String, resetAtMs: Long) -> Unit,
    private val onCancelLimitAlarm: (itemId: Int) -> Unit,
    private val onFlipCompletedProfit: (label: String, netProfitGp: Long) -> Unit,
    private val onStatusToast: (String) -> Unit
) {
    private val store = FlipStore(context.applicationContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val taExecutor = Executors.newSingleThreadExecutor()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    var settings: FlipSettings = store.loadSettings()
        private set
    var items: List<FlipItem> = store.loadItems()
        private set
    var favorites: Set<Int> = store.loadFavorites()
        private set
    var limits: Map<Int, LimitEntry> = store.loadLimits()
        private set
    var slots: List<GeSlot> = store.loadSlots()
        private set
    var ledger: List<FlipRecord> = store.loadLedger()
        private set
    var mappingCache: List<WikiMappingItem> = store.loadMappingCache()
        private set
    var historyMap: Map<Int, ItemHistory> = store.loadHistoryCache()
        private set

    var filter: FlipFilter = FlipFilter()
        private set
    var lastSyncMillis: Long = store.loadLastSyncMillis()
        private set
    var latestRefTimeSec: Long? = store.loadLatestRefTimeSec()
        private set
    var syncStatus: FlipSyncStatus = if (lastSyncMillis > 0L) FlipSyncStatus.LIVE else FlipSyncStatus.SNAPSHOT
        private set
    var lastSyncMessage: String = if (lastSyncMillis > 0L) "Cached live data" else "Built-in 500-item snapshot"
        private set
    var taScanStatus: String = ""
        private set
    var mappingLoading: Boolean = false
        private set

    private val inFlightHistoryIds = HashSet<Int>()
    @Volatile private var taScanRunning = false
    private var lastAnalyzed: List<AnalyzedItem> = emptyList()

    init {
        recompute()
    }

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun notifyChanged() {
        mainHandler.post {
            recompute()
            listeners.forEach { it() }
        }
    }

    fun recompute(): List<AnalyzedItem> {
        val now = System.currentTimeMillis()
        val activeLimits = limits.filterValues { it.resetAtMillis > now }
        if (activeLimits.size != limits.size) {
            limits = activeLimits
            store.saveLimits(limits)
        }
        val list = items.map { item ->
            GeMath.analyzeItem(
                item = item,
                limitResetAtMillis = limits[item.id]?.resetAtMillis,
                nowMillis = now,
                isFavorite = item.id in favorites,
                latestRefTimeSec = latestRefTimeSec,
                history = historyMap[item.id]
            )
        }
        lastAnalyzed = list
        return list
    }

    fun getAnalyzedItems(): List<AnalyzedItem> = lastAnalyzed
    fun getFilteredItems(): List<AnalyzedItem> = GeMath.filterAndSort(lastAnalyzed, filter, settings)
    fun getAnalyzedById(itemId: Int): AnalyzedItem? = lastAnalyzed.firstOrNull { it.item.id == itemId }
    fun getTopOpportunity(): AnalyzedItem? = GeMath.pickTopOpportunity(getFilteredItems())
    fun getLiveItem(itemId: Int): FlipItem? = items.firstOrNull { it.id == itemId }
    fun getHistoryForItem(itemId: Int): ItemHistory? = historyMap[itemId]
    fun isHistoryLoading(itemId: Int): Boolean = itemId in inFlightHistoryIds
    fun getActiveSlotForItem(itemId: Int): GeSlot? = slots.firstOrNull { it.itemId == itemId }

    fun lockedCapitalGp(): Long = slots.sumOf { it.invested }
    fun freeCapitalGp(): Long = (settings.deployableGp - lockedCapitalGp()).coerceAtLeast(0L)

    fun updateFilter(transform: (FlipFilter) -> FlipFilter) {
        filter = transform(filter)
        notifyChanged()
    }

    fun updateSettings(transform: (FlipSettings) -> FlipSettings) {
        settings = transform(settings)
        store.saveSettings(settings)
        notifyChanged()
    }

    fun toggleFavorite(itemId: Int) {
        favorites = if (itemId in favorites) favorites - itemId else favorites + itemId
        store.saveFavorites(favorites)
        notifyChanged()
    }

    fun markLimitHit(itemId: Int, itemName: String) {
        val resetAt = System.currentTimeMillis() + GeMath.FOUR_HOURS_MS
        limits = limits + (itemId to LimitEntry(itemId, itemName, resetAt))
        store.saveLimits(limits)
        if (settings.limitNotifications) {
            onScheduleLimitAlarm(itemId, itemName, resetAt)
        }
        onStatusToast("4h limit timer set for $itemName")
        notifyChanged()
    }

    fun clearLimit(itemId: Int) {
        limits = limits - itemId
        store.saveLimits(limits)
        onCancelLimitAlarm(itemId)
        notifyChanged()
    }

    fun addSlot(
        itemId: Int,
        itemName: String,
        qty: Int,
        buyPrice: Long,
        targetSellPrice: Long,
        taxExempt: Boolean
    ): Boolean {
        if (slots.size >= settings.maxSlots) return false
        val newSlot = GeSlot(
            slotId = UUID.randomUUID().toString(),
            itemId = itemId,
            itemName = itemName,
            qty = qty.coerceAtLeast(1),
            buyPrice = buyPrice.coerceAtLeast(1L),
            targetSellPrice = targetSellPrice.coerceAtLeast(1L),
            status = SlotStatus.BUYING,
            startedAtMillis = System.currentTimeMillis(),
            taxExempt = taxExempt
        )
        slots = listOf(newSlot) + slots
        store.saveSlots(slots)
        onStatusToast("Added $itemName to GE Slot #${slots.size}")
        notifyChanged()
        return true
    }

    fun updateSlotPrices(slotId: String, buyPrice: Long, targetSellPrice: Long, qty: Int) {
        slots = slots.map { s ->
            if (s.slotId != slotId) s
            else s.copy(
                buyPrice = buyPrice.coerceAtLeast(1L),
                targetSellPrice = targetSellPrice.coerceAtLeast(1L),
                qty = qty.coerceAtLeast(1)
            )
        }
        store.saveSlots(slots)
        notifyChanged()
    }

    fun advanceSlotStatus(slotId: String) {
        slots = slots.map { s ->
            if (s.slotId != slotId) s
            else {
                val next = when (s.status) {
                    SlotStatus.BUYING -> SlotStatus.SELLING
                    SlotStatus.SELLING -> SlotStatus.READY
                    SlotStatus.READY -> SlotStatus.READY
                }
                s.copy(status = next)
            }
        }
        store.saveSlots(slots)
        notifyChanged()
    }

    fun removeSlot(slotId: String) {
        slots = slots.filterNot { it.slotId == slotId }
        store.saveSlots(slots)
        notifyChanged()
    }

    fun completeSlot(slotId: String, actualSellPrice: Long, actualQty: Int, creditBondVault: Boolean = true) {
        val slot = slots.firstOrNull { it.slotId == slotId } ?: return
        val qty = actualQty.coerceAtLeast(1)
        val taxPerUnit = GeMath.calcGeTax(actualSellPrice, slot.taxExempt)
        val totalTax = taxPerUnit * qty.toLong()
        val netProfit = (actualSellPrice - taxPerUnit - slot.buyPrice) * qty.toLong()

        val record = FlipRecord(
            id = UUID.randomUUID().toString(),
            itemId = slot.itemId,
            itemName = slot.itemName,
            qty = qty,
            buyPrice = slot.buyPrice,
            sellPrice = actualSellPrice,
            taxPaid = totalTax,
            netProfit = netProfit,
            completedAtMillis = System.currentTimeMillis()
        )
        ledger = listOf(record) + ledger
        slots = slots.filterNot { it.slotId == slotId }
        store.saveLedger(ledger)
        store.saveSlots(slots)
        if (creditBondVault && netProfit > 0L) {
            onFlipCompletedProfit("Flip: ${slot.itemName} (×$qty)", netProfit)
        } else {
            onStatusToast("Completed ${slot.itemName}: ${GeMath.formatSignedGp(netProfit)} gp")
        }
        notifyChanged()
    }

    fun deleteLedgerRecord(recordId: String) {
        ledger = ledger.filterNot { it.id == recordId }
        store.saveLedger(ledger)
        notifyChanged()
    }

    fun clearLedger() {
        ledger = emptyList()
        store.saveLedger(ledger)
        notifyChanged()
    }

    fun addCustomItem(mapping: WikiMappingItem): Boolean {
        if (items.any { it.id == mapping.id }) return false
        val newItem = FlipItem(
            id = mapping.id,
            name = mapping.name,
            category = ItemCategory.CUSTOM,
            limit = mapping.limit.coerceAtLeast(1),
            low = 0L,
            high = 0L,
            vol1hLow = 0L,
            vol1hHigh = 0L,
            vol24hLow = 0L,
            vol24hHigh = 0L,
            taxExempt = mapping.id in DefaultItems.TAX_EXEMPT_IDS,
            isCustom = true
        )
        items = listOf(newItem) + items
        store.saveItems(items)
        onStatusToast("Added ${mapping.name} — syncing live price…")
        notifyChanged()
        syncMarket()
        return true
    }

    fun removeCustomItem(itemId: Int) {
        val target = items.firstOrNull { it.id == itemId } ?: return
        if (!target.isCustom) return
        items = items.filterNot { it.id == itemId }
        store.saveItems(items)
        notifyChanged()
    }

    fun syncIfStale(maxAgeMs: Long = 120_000L) {
        if (System.currentTimeMillis() - lastSyncMillis > maxAgeMs) {
            syncMarket()
        }
    }

    fun syncMarket() {
        if (syncStatus == FlipSyncStatus.SYNCING) return
        syncStatus = FlipSyncStatus.SYNCING
        lastSyncMessage = "Syncing 500+ GE items…"
        notifyChanged()

        val snapshot = items
        executor.execute {
            try {
                val res = FlipWikiClient.fetchMarketUpdate(snapshot)
                val now = System.currentTimeMillis()
                mainHandler.post {
                    val updatedMap = res.items.associateBy { it.id }
                    items = items.map { updatedMap[it.id] ?: it }
                    lastSyncMillis = now
                    if (res.latestRefTimeSec != null) latestRefTimeSec = res.latestRefTimeSec
                    syncStatus = FlipSyncStatus.LIVE
                    lastSyncMessage = "Live (${res.updatedCount} items)"
                    store.saveItems(items)
                    store.saveSyncMeta(lastSyncMillis, latestRefTimeSec)
                    notifyChanged()
                    scanTopCandidatesHistory()
                }
            } catch (_: Exception) {
                mainHandler.post {
                    syncStatus = FlipSyncStatus.OFFLINE
                    lastSyncMessage = "Offline • cached prices"
                    notifyChanged()
                }
            }
        }
    }

    fun ensureHistoryForItem(itemId: Int, force: Boolean = false) {
        val existing = historyMap[itemId]
        val now = System.currentTimeMillis()
        if (!force && existing != null && (now - existing.fetchedAtMillis) < HISTORY_TTL_MS) return
        if (itemId in inFlightHistoryIds) return
        inFlightHistoryIds.add(itemId)
        notifyChanged()

        taExecutor.execute {
            try {
                val fetched = FlipWikiClient.fetchItemHistory(itemId)
                mainHandler.post {
                    inFlightHistoryIds.remove(itemId)
                    if (fetched.hourly.isNotEmpty() || fetched.sixHourly.isNotEmpty()) {
                        historyMap = historyMap + (itemId to fetched)
                        store.saveItemHistory(fetched)
                    }
                    notifyChanged()
                }
            } catch (_: Exception) {
                mainHandler.post {
                    inFlightHistoryIds.remove(itemId)
                    notifyChanged()
                }
            }
        }
    }

    fun scanTopCandidatesHistory(maxItems: Int = 24) {
        if (taScanRunning) return
        val now = System.currentTimeMillis()
        val priorityIds = LinkedHashSet<Int>()
        slots.forEach { priorityIds.add(it.itemId) }
        favorites.forEach { priorityIds.add(it) }
        lastAnalyzed
            .filter { !it.limitReached && it.netMargin > 0L }
            .sortedByDescending { it.rawFlipScore }
            .take(maxItems)
            .forEach { priorityIds.add(it.item.id) }

        val toFetch = priorityIds.filter { id ->
            val h = historyMap[id]
            h == null || (now - h.fetchedAtMillis) >= HISTORY_TTL_MS
        }.take(maxItems)

        if (toFetch.isEmpty()) {
            taScanStatus = "TA ready (${historyMap.size})"
            return
        }

        taScanRunning = true
        taScanStatus = "TA 0/${toFetch.size}"
        notifyChanged()

        taExecutor.execute {
            var done = 0
            try {
                for (id in toFetch) {
                    runCatching {
                        val fetched = FlipWikiClient.fetchItemHistory(id)
                        if (fetched.hourly.isNotEmpty() || fetched.sixHourly.isNotEmpty()) {
                            mainHandler.post {
                                historyMap = historyMap + (id to fetched)
                                store.saveItemHistory(fetched)
                            }
                        }
                    }
                    done++
                    val cur = done
                    if (cur % 4 == 0 || cur == toFetch.size) {
                        mainHandler.post {
                            taScanStatus = if (cur < toFetch.size) "TA $cur/${toFetch.size}" else "TA ready (${historyMap.size})"
                            notifyChanged()
                        }
                    }
                    try {
                        Thread.sleep(320L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } finally {
                taScanRunning = false
                mainHandler.post {
                    if (taScanStatus.startsWith("TA ") && !taScanStatus.startsWith("TA ready")) {
                        taScanStatus = "TA ready (${historyMap.size})"
                    }
                    notifyChanged()
                }
            }
        }
    }

    fun loadWikiMapping(onResult: (List<WikiMappingItem>, String?) -> Unit) {
        if (mappingCache.isNotEmpty()) {
            onResult(mappingCache, null)
            return
        }
        if (mappingLoading) return
        mappingLoading = true
        executor.execute {
            try {
                val loaded = FlipWikiClient.fetchMapping()
                mainHandler.post {
                    mappingCache = loaded
                    mappingLoading = false
                    store.saveMappingCache(loaded)
                    onResult(loaded, null)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    mappingLoading = false
                    onResult(emptyList(), e.message ?: "Failed to load Wiki item list")
                }
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        taExecutor.shutdownNow()
    }

    companion object {
        private const val HISTORY_TTL_MS: Long = 45L * 60L * 1000L
    }
}

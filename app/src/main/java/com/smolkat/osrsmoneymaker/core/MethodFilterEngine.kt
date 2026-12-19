package com.smolkat.osrsmoneymaker.core

import kotlin.math.abs

object MethodFilterEngine {
    fun filterAndSort(
        items: List<ComputedMethod>,
        filter: FilterState,
        favorites: Set<String>
    ): List<ComputedMethod> {
        val q = filter.query.trim().lowercase()

        val filtered = items.asSequence().filter { c ->
            val m = c.method

            if (filter.hideObsolete && m.obsolete) return@filter false
            if (filter.hideRisky && m.risky) return@filter false
            if (filter.hideUntradeable && m.kind == GuideKind.UNTRADEABLE) return@filter false
            if (filter.f2pOnly && m.members) return@filter false
            if (filter.favoritesOnly && !favorites.contains(m.id)) return@filter false
            if (filter.profitableOnly && c.primaryProfit <= 0L) return@filter false
            if (filter.maxStartupGp > 0L && c.startupCapital > filter.maxStartupGp) return@filter false

            if (filter.category != MethodCategory.ALL) {
                if (filter.category == MethodCategory.RECURRING) {
                    if (m.kind != GuideKind.RECURRING && m.category != MethodCategory.RECURRING) return@filter false
                } else if (m.category != filter.category) {
                    return@filter false
                }
            }

            if (filter.allowedEfforts.isNotEmpty() && !filter.allowedEfforts.contains(m.effort)) {
                return@filter false
            }

            when (filter.levelMode) {
                LevelFilterMode.UNLOCKED -> {
                    if (c.unlockStatus != UnlockStatus.UNLOCKED && c.unlockStatus != UnlockStatus.REC_MISSING) {
                        return@filter false
                    }
                }
                LevelFilterMode.ALMOST -> {
                    if (c.unlockStatus == UnlockStatus.LOCKED) return@filter false
                }
                LevelFilterMode.ALL -> Unit
            }

            if (q.isNotEmpty()) {
                val matched = m.title.lowercase().contains(q) ||
                    m.location.lowercase().contains(q) ||
                    m.category.label.lowercase().contains(q) ||
                    m.quests.any { it.lowercase().contains(q) } ||
                    m.skills.any { it.skill.displayName.lowercase().contains(q) } ||
                    m.outputs.any { it.name.lowercase().contains(q) } ||
                    m.inputs.any { it.name.lowercase().contains(q) }
                if (!matched) return@filter false
            }

            true
        }

        val comparator: Comparator<ComputedMethod> = when (filter.sortMode) {
            SortMode.SMART -> compareByDescending<ComputedMethod> { it.smartScore }
                .thenByDescending { it.primaryProfit }
            SortMode.PROFIT_HR -> compareByDescending<ComputedMethod> { it.netProfitPerHour }
                .thenBy { it.method.title }
            SortMode.RECURRING_EFF -> compareByDescending<ComputedMethod> { it.effectiveProfitPerHour }
                .thenByDescending { it.netProfitPerRun }
            SortMode.LOW_EFFORT -> compareByDescending<ComputedMethod> {
                val weight = when (it.method.effort) {
                    EffortLevel.LOW -> 1.45
                    EffortLevel.MODERATE -> 1.0
                    EffortLevel.HIGH -> 0.55
                    EffortLevel.UNKNOWN -> 0.85
                }
                if (it.primaryProfit > 0) it.primaryProfit * weight else it.primaryProfit.toDouble()
            }
            SortMode.ROI -> compareByDescending<ComputedMethod> {
                if (it.inputCostPerHour > 0L && it.primaryProfit > 0L) it.roiPercent else Double.NEGATIVE_INFINITY
            }.thenByDescending { it.primaryProfit }
            SortMode.XP_HR -> compareByDescending<ComputedMethod> { it.totalXpPerHour }
                .thenByDescending { it.primaryProfit }
            SortMode.LOW_CAPITAL -> compareBy<ComputedMethod> { it.startupCapital }
                .thenByDescending { it.primaryProfit }
            SortMode.CLOSEST_UNLOCK -> compareBy<ComputedMethod> {
                when (it.unlockStatus) {
                    UnlockStatus.ALMOST_THERE -> 0
                    UnlockStatus.REC_MISSING -> 1
                    UnlockStatus.UNLOCKED -> 2
                    UnlockStatus.LOCKED -> 3
                }
            }.thenBy { it.totalMissingLevels }
                .thenByDescending { it.primaryProfit }
            SortMode.ALPHA -> compareBy<ComputedMethod> { it.method.title.lowercase() }
        }

        return filtered.sortedWith(comparator).toList()
    }

    /**
     * Returns short actionable recommendation explaining why a method fits the player.
     */
    fun buildInsightBadge(c: ComputedMethod): String {
        val m = c.method
        return when {
            m.obsolete -> "Obsolete guide"
            c.unlockStatus == UnlockStatus.ALMOST_THERE && c.missingRequired.isNotEmpty() -> {
                val g = c.missingRequired.maxByOrNull { it.deficit }!!
                "+${g.deficit} ${g.skill.shortName} away"
            }
            m.effort == EffortLevel.LOW && c.primaryProfit >= 500_000L -> "Great AFK"
            m.kind == GuideKind.RECURRING && c.netProfitPerRun >= 100_000L ->
                "${Formatters.formatGp(c.netProfitPerRun)}/run"
            c.roiPercent >= 200.0 && c.inputCostPerHour >= 50_000L -> "High ROI"
            c.totalXpPerHour >= 100_000L && c.primaryProfit > 0L -> "XP + GP"
            abs(c.profitDeltaVsWiki) >= 250_000L && c.profitDeltaVsWiki > 0L -> "Trending up"
            abs(c.profitDeltaVsWiki) >= 250_000L && c.profitDeltaVsWiki < 0L -> "Trending down"
            else -> ""
        }
    }
}

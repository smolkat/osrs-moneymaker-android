package com.smolkat.osrsmoneymaker.core

import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToLong

object ProfitCalculator {
    const val COINS_ITEM_ID = 995
    const val GE_TAX_CAP = 5_000_000L
    const val GE_TAX_THRESHOLD = 50L
    const val GE_TAX_RATE = 0.02

    /**
     * Exact Old School RuneScape Grand Exchange tax:
     * 2% rounded down, capped at 5,000,000 gp per item, on items sold for >= 50 gp.
     * Coins (995), Old School Bonds (13190), and Wiki tax-exempt items incur 0 gp tax.
     */
    fun geTaxPerItem(unitSellPrice: Long, itemId: Int, taxExempt: Boolean): Long {
        return OsrsMath.geTaxPerUnit(unitSellPrice, itemId, taxExempt)
    }

    fun resolveUnitPrice(
        flow: ItemFlow,
        isOutput: Boolean,
        latestPrices: Map<Int, ItemPriceQuote>,
        avg1hPrices: Map<Int, ItemPriceQuote>,
        mode: PriceMode
    ): Pair<Long, Boolean> {
        if (flow.itemId == COINS_ITEM_ID) return 1L to true
        if (flow.itemId <= 0) return flow.fallbackUnitPrice.coerceAtLeast(0L) to false

        val quote = when (mode) {
            PriceMode.AVG_1H -> avg1hPrices[flow.itemId] ?: latestPrices[flow.itemId]
            else -> latestPrices[flow.itemId]
        }

        if (quote != null && (quote.high > 0L || quote.low > 0L)) {
            val high = if (quote.high > 0L) quote.high else quote.low
            val low = if (quote.low > 0L) quote.low else quote.high
            val picked = when (mode) {
                PriceMode.INSTANT -> if (isOutput) low else high
                PriceMode.OPTIMISTIC -> if (isOutput) high else low
                PriceMode.MID, PriceMode.AVG_1H -> (high + low) / 2L
            }
            if (picked > 0L) return picked to true
        }

        return flow.fallbackUnitPrice.coerceAtLeast(0L) to false
    }

    fun compute(
        method: MoneyMethod,
        profile: PlayerProfile,
        latestPrices: Map<Int, ItemPriceQuote>,
        avg1hPrices: Map<Int, ItemPriceQuote>,
        settings: AppSettings,
        customKphOverride: Double? = null
    ): ComputedMethod {
        val defaultKph = if (method.kph > 0.0) method.kph else 1.0
        val hasCustomKph = customKphOverride != null && customKphOverride > 0.0
        val activeKph = if (hasCustomKph) customKphOverride!! else defaultKph
        val kphScale = if (defaultKph > 0.0) activeKph / defaultKph else 1.0

        val isRecurring = method.kind == GuideKind.RECURRING

        var totalItems = 0
        var liveItems = 0

        val inputLines = mutableListOf<ComputedItemLine>()
        var rawInputTotal = 0.0
        for (flow in method.inputs) {
            val (unitPrice, isLive) = resolveUnitPrice(flow, false, latestPrices, avg1hPrices, settings.priceMode)
            if (flow.itemId > 0 && flow.itemId != COINS_ITEM_ID) {
                totalItems++
                if (isLive) liveItems++
            }
            val qtyScaled = if (isRecurring) {
                flow.qty * (if (hasCustomKph) kphScale else 1.0)
            } else if (flow.perKill) {
                flow.qty * activeKph
            } else {
                // Fixed hourly overhead (e.g., Blast Furnace 72k coffer fee, stamina pots)
                // stays constant per hour regardless of personal KPH/bars per hour.
                flow.qty
            }
            val totalVal = qtyScaled * unitPrice
            rawInputTotal += totalVal
            inputLines.add(
                ComputedItemLine(
                    flow = flow,
                    qtyPerHour = qtyScaled,
                    unitPrice = unitPrice,
                    unitTax = 0L,
                    totalValuePerHour = totalVal.roundToLong(),
                    totalTaxPerHour = 0L,
                    isLive = isLive
                )
            )
        }

        val outputLines = mutableListOf<ComputedItemLine>()
        var rawOutputGross = 0.0
        var rawOutputTax = 0.0
        for (flow in method.outputs) {
            val (unitPrice, isLive) = resolveUnitPrice(flow, true, latestPrices, avg1hPrices, settings.priceMode)
            if (flow.itemId > 0 && flow.itemId != COINS_ITEM_ID) {
                totalItems++
                if (isLive) liveItems++
            }
            val unitTax = if (settings.applyGeTax) {
                geTaxPerItem(unitPrice, flow.itemId, flow.taxExempt)
            } else {
                0L
            }
            val qtyScaled = if (isRecurring) {
                flow.qty * (if (hasCustomKph) kphScale else 1.0)
            } else if (flow.perKill) {
                flow.qty * activeKph
            } else {
                // Fixed hourly drop/output stays constant per hour regardless of KPH override.
                flow.qty
            }
            val grossVal = qtyScaled * unitPrice
            val taxVal = qtyScaled * unitTax
            rawOutputGross += grossVal
            rawOutputTax += taxVal
            outputLines.add(
                ComputedItemLine(
                    flow = flow,
                    qtyPerHour = qtyScaled,
                    unitPrice = unitPrice,
                    unitTax = unitTax,
                    totalValuePerHour = grossVal.roundToLong(),
                    totalTaxPerHour = taxVal.roundToLong(),
                    isLive = isLive
                )
            )
        }

        val liveCoverage = if (totalItems > 0) liveItems.toFloat() / totalItems.toFloat() else 1f
        val hasFlows = method.inputs.isNotEmpty() || method.outputs.isNotEmpty()

        val grossOutputLong: Long
        val taxLong: Long
        val inputCostLong: Long
        val netPerHour: Long
        val netPerRun: Long
        val effectiveProfitPerHour: Long

        if (hasFlows) {
            grossOutputLong = rawOutputGross.roundToLong()
            taxLong = rawOutputTax.roundToLong()
            inputCostLong = rawInputTotal.roundToLong()
            val netCalc = grossOutputLong - taxLong - inputCostLong
            if (isRecurring) {
                netPerRun = netCalc
                effectiveProfitPerHour = if (method.activityMinutes > 0.0) {
                    (netCalc * (60.0 / method.activityMinutes)).roundToLong()
                } else {
                    netCalc
                }
                netPerHour = effectiveProfitPerHour
            } else {
                netPerHour = netCalc
                netPerRun = if (activeKph > 0.0) (netCalc / activeKph).roundToLong() else netCalc
                effectiveProfitPerHour = netCalc
            }
        } else {
            // Fallback to wiki reported profit for special pages without structured item flows
            val scaledWiki = (method.wikiProfit * kphScale).roundToLong()
            grossOutputLong = scaledWiki.coerceAtLeast(0L)
            taxLong = 0L
            inputCostLong = 0L
            netPerHour = scaledWiki
            netPerRun = if (isRecurring) scaledWiki else (scaledWiki / activeKph).roundToLong()
            effectiveProfitPerHour = if (isRecurring && method.activityMinutes > 0.0) {
                (scaledWiki * (60.0 / method.activityMinutes)).roundToLong()
            } else {
                scaledWiki
            }
        }

        val startupCapital = inputCostLong.coerceAtLeast(0L)
        val roiPercent = if (inputCostLong > 0L) {
            val baseNet = if (isRecurring) netPerRun else netPerHour
            (baseNet.toDouble() / inputCostLong.toDouble()) * 100.0
        } else {
            0.0
        }

        val totalXp = method.xpRates.sumOf { it.xpPerHour * kphScale }.roundToLong()
        val gpPerXp = if (totalXp > 0L) netPerHour.toDouble() / totalXp.toDouble() else 0.0

        val wikiCompare = if (isRecurring) netPerRun else netPerHour
        val profitDelta = wikiCompare - (method.wikiProfit * kphScale).roundToLong()

        // Evaluate skill requirements (handle OR groups cleanly)
        val reqSkills = method.skills.filter { !it.recommended }
        val recSkills = method.skills.filter { it.recommended }

        val missingReq = mutableListOf<SkillGap>()
        // Group consecutive isOr entries: met if ANY in the OR group is met
        var i = 0
        while (i < reqSkills.size) {
            val current = reqSkills[i]
            if (current.isOr) {
                val orGroup = mutableListOf(current)
                var j = i + 1
                while (j < reqSkills.size && reqSkills[j].isOr) {
                    orGroup.add(reqSkills[j])
                    j++
                }
                val anyMet = orGroup.any { profile.levelOf(it.skill) >= it.level }
                if (!anyMet) {
                    val closest = orGroup.minByOrNull { it.level - profile.levelOf(it.skill) }!!
                    missingReq.add(
                        SkillGap(closest.skill, closest.level, profile.levelOf(closest.skill), false)
                    )
                }
                i = j
            } else {
                val lvl = profile.levelOf(current.skill)
                if (lvl < current.level) {
                    missingReq.add(SkillGap(current.skill, current.level, lvl, false))
                }
                i++
            }
        }

        val missingRec = mutableListOf<SkillGap>()
        for (req in recSkills) {
            val lvl = profile.levelOf(req.skill)
            if (lvl < req.level) {
                missingRec.add(SkillGap(req.skill, req.level, lvl, true))
            }
        }

        val maxDeficit = missingReq.maxOfOrNull { it.deficit } ?: 0
        val totalReqDeficit = missingReq.sumOf { it.deficit }

        val unlockStatus = when {
            missingReq.isNotEmpty() && maxDeficit <= 5 && totalReqDeficit <= 10 -> UnlockStatus.ALMOST_THERE
            missingReq.isNotEmpty() -> UnlockStatus.LOCKED
            profile.requireRecommended && missingRec.isNotEmpty() -> UnlockStatus.ALMOST_THERE
            missingRec.isNotEmpty() -> UnlockStatus.REC_MISSING
            else -> UnlockStatus.UNLOCKED
        }

        val smartScore = computeSmartScore(
            method = method,
            profile = profile,
            profitPerHour = effectiveProfitPerHour,
            unlockStatus = unlockStatus,
            totalReqDeficit = totalReqDeficit,
            roiPercent = roiPercent,
            totalXp = totalXp
        )

        return ComputedMethod(
            method = method,
            activeKph = activeKph,
            hasCustomKph = hasCustomKph,
            grossOutputPerHour = grossOutputLong,
            taxPerHour = taxLong,
            inputCostPerHour = inputCostLong,
            netProfitPerHour = netPerHour,
            netProfitPerRun = netPerRun,
            effectiveProfitPerHour = effectiveProfitPerHour,
            startupCapital = startupCapital,
            roiPercent = roiPercent,
            totalXpPerHour = totalXp,
            gpPerXp = gpPerXp,
            profitDeltaVsWiki = profitDelta,
            liveCoverage = liveCoverage,
            unlockStatus = unlockStatus,
            missingRequired = missingReq.sortedByDescending { it.deficit },
            missingRecommended = missingRec.sortedByDescending { it.deficit },
            smartScore = smartScore,
            inputLines = inputLines.sortedByDescending { it.totalValuePerHour },
            outputLines = outputLines.sortedByDescending { it.totalValuePerHour }
        )
    }

    /**
     * Intelligent ranking score blending dynamic GP/hr, effort preference,
     * character unlock status, membership match, and bonus XP/ROI utility.
     */
    private fun computeSmartScore(
        method: MoneyMethod,
        profile: PlayerProfile,
        profitPerHour: Long,
        unlockStatus: UnlockStatus,
        totalReqDeficit: Int,
        roiPercent: Double,
        totalXp: Long
    ): Double {
        if (profitPerHour <= 0L) return -1000.0 + (profitPerHour / 100_000.0)

        // Log-scaled GP/hr keeps 15m/hr bosses strong without completely burying 1.5m/hr AFK gems
        var score = ln(profitPerHour.toDouble() + 1000.0) * 14.0

        // Effort alignment against user's comfort effort
        val effortDiff = method.effort.rank - profile.comfortEffort.rank
        score += when {
            effortDiff < 0 -> 12.0   // Easier than comfort level = nice bonus
            effortDiff == 0 -> 8.0   // Matches comfort level
            effortDiff == 1 -> -14.0 // One tier harder
            else -> -32.0            // Much more intense than desired
        }

        // Character unlock match
        score += when (unlockStatus) {
            UnlockStatus.UNLOCKED -> 28.0
            UnlockStatus.REC_MISSING -> 18.0
            UnlockStatus.ALMOST_THERE -> 4.0 - (totalReqDeficit * 1.5)
            UnlockStatus.LOCKED -> -40.0 - (totalReqDeficit * 0.5)
        }

        // Membership match
        if (!profile.isMember && method.members) {
            score -= 60.0
        }

        // Obsolete / risky penalties
        if (method.obsolete) score -= 50.0
        if (method.risky) score -= 8.0

        // Small bonuses for passive XP & high ROI
        if (totalXp >= 20_000L) score += min(6.0, totalXp / 25_000.0)
        if (roiPercent >= 50.0) score += min(5.0, roiPercent / 50.0)

        return score
    }
}

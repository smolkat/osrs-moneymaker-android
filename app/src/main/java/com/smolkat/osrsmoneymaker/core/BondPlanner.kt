package com.smolkat.osrsmoneymaker.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

object BondPlanner {

    fun evaluateRoutine(
        def: RoutineDef,
        latestPrices: Map<Int, ItemPriceQuote>,
        avg1hPrices: Map<Int, ItemPriceQuote>,
        profile: PlayerProfile,
        settings: AppSettings,
        bondState: BondState,
        cooldownEndsMs: Map<String, Long>,
        nowMs: Long,
        overrideId: String? = null,
        overrideTitle: String? = null,
        variantLabel: String = ""
    ): RoutineEval {
        val idKey = overrideId ?: def.id
        val rawRateMult = bondState.methodRateMultipliers[idKey]
            ?: bondState.methodRateMultipliers[def.id]
            ?: 1.0
        val rateMult = rawRateMult.coerceIn(0.1, 5.0)

        val customDur = bondState.methodDurationOverrides[idKey]
            ?: bondState.methodDurationOverrides[def.id]
        val effectiveMinutes = (customDur ?: def.activeMinutes).coerceIn(0.25, 120.0)

        val sessionScale = if (def.kind == RoutineKind.HOURLY_MMG || def.kind == RoutineKind.F2P_SESSION) {
            if (def.activeMinutes > 0.0) effectiveMinutes / def.activeMinutes else 1.0
        } else {
            1.0
        }

        val patchMult = if (def.scalesWithHerbPatches) bondState.herbPatches.coerceIn(4, 10).toDouble() else 1.0
        val diaryMult = if (def.scalesWithVarrockDiary) bondState.varrockDiary.battlestaves.coerceAtLeast(15).toDouble() else 1.0
        val baseRate = if (def.baseRate > 0.0) def.baseRate else 1.0
        val isHourlyMethod = def.kind == RoutineKind.HOURLY_MMG
        val hasFlows = def.inputs.isNotEmpty() || def.outputs.isNotEmpty()

        fun flowQty(flow: RoutineItemFlow): Double {
            return if (isHourlyMethod) {
                val hours = effectiveMinutes / 60.0
                if (flow.perKill) {
                    flow.qty * baseRate * rateMult * hours
                } else {
                    flow.qty * hours
                }
            } else {
                flow.qty * patchMult * diaryMult * rateMult * sessionScale
            }
        }

        val grossGp: Long
        val inputGp: Long
        val taxGp: Long
        val netGp: Long
        val usesWikiFallback: Boolean

        if (hasFlows) {
            var inputCost = 0.0
            for (inp in def.inputs) {
                val unit = OsrsMath.resolveBuyPrice(
                    latestPrices[inp.itemId],
                    avg1hPrices[inp.itemId],
                    settings.priceMode,
                    inp.fallbackPrice,
                    inp.itemId
                )
                inputCost += unit.toDouble() * flowQty(inp)
            }

            var grossOut = 0.0
            var totalTax = 0.0
            for (out in def.outputs) {
                val unit = OsrsMath.resolveSellPrice(
                    latestPrices[out.itemId],
                    avg1hPrices[out.itemId],
                    settings.priceMode,
                    out.fallbackPrice,
                    out.itemId
                )
                val tax = if (settings.applyGeTax) {
                    OsrsMath.geTaxPerUnit(unit, out.itemId, out.taxExempt)
                } else 0L
                val qty = flowQty(out)
                grossOut += unit.toDouble() * qty
                totalTax += tax.toDouble() * qty
            }

            grossGp = grossOut.roundToLong()
            inputGp = inputCost.roundToLong()
            taxGp = totalTax.roundToLong()
            netGp = grossGp - inputGp - taxGp
            usesWikiFallback = false
        } else {
            val hours = if (isHourlyMethod) effectiveMinutes / 60.0 else sessionScale
            val est = (def.wikiProfitPerHr.toDouble() * rateMult * hours).roundToLong()
            grossGp = est.coerceAtLeast(0L)
            inputGp = 0L
            taxGp = 0L
            netGp = est
            usesWikiFallback = true
        }

        val gpPerMin = if (effectiveMinutes > 0.0) (netGp / effectiveMinutes).roundToLong() else netGp
        val gpPerHr = gpPerMin * 60L

        val missingParts = ArrayList<String>()
        for ((skill, reqLvl) in def.reqSkills) {
            val cur = profile.levelOf(skill)
            if (cur < reqLvl) {
                missingParts.add("+${reqLvl - cur} ${skill.shortName}")
            }
        }
        if (def.reqDiary != DiaryTier.NONE && bondState.varrockDiary.rank < def.reqDiary.rank) {
            missingParts.add("Varrock ${def.reqDiary.shortLabel}")
        }
        if (def.id == "miscellania" && !bondState.miscellaniaUnlocked) {
            missingParts.add("Enable in Profile")
        }
        if (def.id == "nmz_herb_boxes" && !bondState.nmzHerbBoxesUnlocked) {
            missingParts.add("Enable in Profile")
        }

        val cooldownEnd = cooldownEndsMs[idKey] ?: 0L
        val remaining = (cooldownEnd - nowMs).coerceAtLeast(0L)
        val unlocked = missingParts.isEmpty()
        val hasCustomRate = abs(rateMult - 1.0) > 0.005 || (customDur != null && abs(customDur - def.activeMinutes) > 0.05)

        return RoutineEval(
            def = if (overrideId != null || overrideTitle != null) {
                def.copy(id = idKey, title = overrideTitle ?: def.title)
            } else {
                def
            },
            grossOutGp = grossGp,
            inputCostGp = inputGp,
            geTaxGp = taxGp,
            netProfitGp = netGp,
            gpPerActiveMin = gpPerMin,
            gpPerHour = gpPerHr,
            unlocked = unlocked,
            missingReqs = missingParts.joinToString(", "),
            cooldownEndMs = cooldownEnd,
            cooldownRemainingMs = remaining,
            isReady = remaining <= 0L,
            variantLabel = variantLabel,
            rateMultiplier = rateMult,
            effectiveActiveMinutes = effectiveMinutes,
            effectiveRate = baseRate * rateMult,
            hasCustomRate = hasCustomRate,
            usesWikiFallback = usesWikiFallback
        )
    }

    /** Wraps a computed MMG hourly method as a 15-minute healthy micro-session RoutineEval. */
    fun wrapMmgAsMicroSession(
        c: ComputedMethod,
        bondState: BondState,
        favorites: Set<String>
    ): RoutineEval {
        val m = c.method
        val customDur = bondState.methodDurationOverrides[m.id] ?: 15.0
        val effectiveMinutes = customDur.coerceIn(1.0, 120.0)
        val hours = effectiveMinutes / 60.0
        val netGp = (c.netProfitPerHour.toDouble() * hours).roundToLong()
        val grossGp = (c.grossOutputPerHour.toDouble() * hours).roundToLong()
        val inGp = (c.inputCostPerHour.toDouble() * hours).roundToLong()
        val taxGp = (c.taxPerHour.toDouble() * hours).roundToLong()
        val gpPerMin = (netGp / effectiveMinutes).roundToLong()
        val unlocked = c.unlockStatus == UnlockStatus.UNLOCKED || c.unlockStatus == UnlockStatus.REC_MISSING
        val missing = if (!unlocked && c.missingRequired.isNotEmpty()) {
            c.missingRequired.joinToString(", ") { "+${it.deficit} ${it.skill.shortName}" }
        } else ""
        val def = RoutineDef(
            id = m.id,
            title = m.title,
            shortTitle = if (m.title.length > 28) m.title.take(26) + "…" else m.title,
            kind = RoutineKind.HOURLY_MMG,
            activeMinutes = 15.0,
            cooldownHours = 0.0,
            membersOnly = m.members,
            category = m.category.label,
            effort = m.effort,
            baseRate = m.kph,
            rateUnit = m.kphName,
            wikiProfitPerHr = m.wikiProfit,
            risky = m.risky,
            tip = if (m.id in favorites) "Pinned favorite guide from Explore." else "15m micro-session from Wiki Money Making Guide."
        )
        return RoutineEval(
            def = def,
            grossOutGp = grossGp,
            inputCostGp = inGp,
            geTaxGp = taxGp,
            netProfitGp = netGp,
            gpPerActiveMin = gpPerMin,
            gpPerHour = c.netProfitPerHour,
            unlocked = unlocked,
            missingReqs = missing,
            cooldownEndMs = 0L,
            cooldownRemainingMs = 0L,
            isReady = true,
            variantLabel = m.category.label,
            rateMultiplier = if (m.kph > 0.0) c.activeKph / m.kph else 1.0,
            effectiveActiveMinutes = effectiveMinutes,
            effectiveRate = c.activeKph,
            hasCustomRate = c.hasCustomKph || bondState.methodDurationOverrides.containsKey(m.id),
            usesWikiFallback = m.inputs.isEmpty() && m.outputs.isEmpty(),
            mmgMethodId = m.id
        )
    }

    fun rankHerbs(
        latestPrices: Map<Int, ItemPriceQuote>,
        avg1hPrices: Map<Int, ItemPriceQuote>,
        profile: PlayerProfile,
        settings: AppSettings,
        bondState: BondState,
        cooldownEndsMs: Map<String, Long>,
        nowMs: Long
    ): List<HerbRankEntry> {
        return BondCatalog.HERB_RUNS.map { def ->
            val ev = evaluateRoutine(def, latestPrices, avg1hPrices, profile, settings, bondState, cooldownEndsMs, nowMs)
            HerbRankEntry(
                id = def.id,
                herbName = def.shortTitle,
                farmingReq = def.reqSkills[Skill.FARMING] ?: 1,
                netProfitGp = ev.netProfitGp,
                gpPerMin = ev.gpPerActiveMin,
                unlocked = ev.unlocked,
                rateMultiplier = ev.rateMultiplier
            )
        }.sortedByDescending { it.netProfitGp }
    }

    fun evaluateCuratedRoutines(
        latestPrices: Map<Int, ItemPriceQuote>,
        avg1hPrices: Map<Int, ItemPriceQuote>,
        profile: PlayerProfile,
        settings: AppSettings,
        bondState: BondState,
        cooldownEndsMs: Map<String, Long>,
        favorites: Set<String>,
        nowMs: Long
    ): List<RoutineEval> {
        val list = ArrayList<RoutineEval>(18)

        // 1. Best Herb Run (highest profit unlocked herb, or lowest-req herb if <32 Farming)
        val herbEvals = BondCatalog.HERB_RUNS.map {
            evaluateRoutine(it, latestPrices, avg1hPrices, profile, settings, bondState, cooldownEndsMs, nowMs)
        }
        val chosenHerb = herbEvals.filter { it.unlocked }.maxByOrNull { it.netProfitGp }
            ?: herbEvals.minByOrNull { it.def.reqSkills[Skill.FARMING] ?: 99 }!!
        list.add(
            evaluateRoutine(
                chosenHerb.def,
                latestPrices,
                avg1hPrices,
                profile,
                settings,
                bondState,
                cooldownEndsMs,
                nowMs,
                overrideId = "best_herb_run",
                overrideTitle = "Best Herb Run (${chosenHerb.def.shortTitle})",
                variantLabel = "${bondState.herbPatches} patches"
            )
        )

        // 2. Best Bird House Run (highest unlocked Hunter tier)
        val bhEvals = BondCatalog.BIRDHOUSE_RUNS.map {
            evaluateRoutine(it, latestPrices, avg1hPrices, profile, settings, bondState, cooldownEndsMs, nowMs)
        }
        val chosenBh = bhEvals.filter { it.unlocked }.maxByOrNull { it.netProfitGp }
            ?: bhEvals.minByOrNull { it.def.reqSkills[Skill.HUNTER] ?: 99 }!!
        list.add(
            evaluateRoutine(
                chosenBh.def,
                latestPrices,
                avg1hPrices,
                profile,
                settings,
                bondState,
                cooldownEndsMs,
                nowMs,
                overrideId = "best_birdhouse",
                overrideTitle = chosenBh.def.title,
                variantLabel = "4 traps"
            )
        )

        // 3. Standalone curated recurring, daily, multi-day & F2P launchpad routines
        for (def in BondCatalog.STANDALONE_ROUTINES) {
            val vLabel = if (def.scalesWithVarrockDiary) {
                "${bondState.varrockDiary.battlestaves.coerceAtLeast(15)} staves"
            } else ""
            list.add(
                evaluateRoutine(def, latestPrices, avg1hPrices, profile, settings, bondState, cooldownEndsMs, nowMs, variantLabel = vLabel)
            )
        }

        return list.sortedWith(
            compareByDescending<RoutineEval> { it.unlocked }
                .thenByDescending { it.def.id in favorites }
                .thenByDescending { it.isReady }
                .thenByDescending { it.gpPerActiveMin }
        )
    }

    fun isSupersededRecurringTitle(title: String): Boolean {
        val low = title.trim().lowercase()
        return BondCatalog.SUPERSEDED_RECURRING_PATTERNS.any { low.contains(it) }
    }

    fun buildDailyPlan(
        bondPrice: Long,
        curatedRoutines: List<RoutineEval>,
        hourlyMmgPool: List<RoutineEval>,
        profile: PlayerProfile,
        bondState: BondState,
        favorites: Set<String>,
        todayStats: DailyStats
    ): DailyPlan {
        val safeBond = bondPrice.coerceAtLeast(1_000_000L)
        val rawDaily = safeBond / OsrsMath.BOND_DURATION_DAYS.toLong()
        val restDaysPerWk = bondState.wellness.restDaysPerWeek.coerceIn(0, 4)
        val activeDaysPerBond = (OsrsMath.BOND_DURATION_DAYS - restDaysPerWk * 2).coerceIn(6, 14)
        val adjustedDaily = ceil(safeBond.toDouble() / activeDaysPerBond.toDouble()).toLong()

        val isF2p = !profile.isMember
        val passiveGp = if (isF2p) (bondState.passiveFlipGpPerDay / 2L).coerceAtLeast(0L)
        else bondState.passiveFlipGpPerDay.coerceAtLeast(0L)

        val activeNeeded = (adjustedDaily - passiveGp).coerceAtLeast(0L)
        val loggedGp = todayStats.loggedGp
        val loggedMin = todayStats.loggedMinutes
        val capMin = bondState.wellness.dailyCapMinutes.coerceIn(5, 120)
        val remainingGp = (activeNeeded - loggedGp).coerceAtLeast(0L)
        val remainingMin = (capMin - loggedMin).coerceAtLeast(0.0)

        val isTargetMet = remainingGp <= 0L
        val isCapReached = loggedMin >= capMin.toDouble()

        val runwayDays = if (rawDaily > 0L) bondState.vaultGp.toDouble() / rawDaily.toDouble() else 0.0
        val surplus = bondState.vaultGp - safeBond

        val recurringPool = curatedRoutines.filter { ev ->
            ev.unlocked && ev.netProfitGp > 0L &&
                (if (isF2p) !ev.def.membersOnly else ev.def.kind != RoutineKind.F2P_SESSION)
        }.sortedWith(
            compareByDescending<RoutineEval> { it.isReady }
                .thenByDescending { it.gpPerActiveMin }
        )

        val hourlyPool = hourlyMmgPool.filter { ev ->
            ev.unlocked && ev.netProfitGp > 0L &&
                !ev.def.risky &&
                (!isF2p || !ev.def.membersOnly) &&
                (ev.def.id in favorites ||
                    (bondState.includeHourlyInPlan && ev.def.effort.rank <= bondState.maxAutoPlanEffort.rank))
        }.sortedWith(
            compareByDescending<RoutineEval> { it.def.id in favorites }
                .thenByDescending { it.gpPerActiveMin }
        )

        val suggested = ArrayList<RoutineEval>()
        var planMin = 0.0
        var planGp = 0L

        if (!isTargetMet && !isCapReached) {
            for (ev in recurringPool) {
                if (planGp >= remainingGp) break
                val dur = ev.effectiveActiveMinutes
                if (suggested.isNotEmpty() && planMin + dur > remainingMin + 0.5) continue
                if (!ev.isReady) continue
                suggested.add(ev)
                planMin += dur
                planGp += ev.netProfitGp
                if (suggested.size >= 4) break
            }

            if (planGp < remainingGp && suggested.size < 5) {
                val leftMin = (remainingMin - planMin).coerceAtLeast(0.0)
                val bestHourly = hourlyPool.firstOrNull { it.effectiveActiveMinutes <= leftMin + 1.0 }
                    ?: if (suggested.isEmpty()) hourlyPool.firstOrNull() else null
                if (bestHourly != null) {
                    suggested.add(bestHourly)
                    planMin += bestHourly.effectiveActiveMinutes
                    planGp += bestHourly.netProfitGp
                }
            }
        }

        val headline = when {
            surplus >= 0L && isTargetMet -> "Bonded & Balanced!"
            isTargetMet -> "Done for Today — Log Off!"
            isCapReached -> "Time Cap Reached — Rest!"
            suggested.isEmpty() -> "Routines Growing — Live Life"
            else -> "${Formatters.formatGp(remainingGp)} left · ~${Formatters.formatDurationMinutes(planMin)}"
        }

        val guidance = when {
            isTargetMet -> "You hit today's bond share (${Formatters.formatGp(adjustedDaily)}/active day with $restDaysPerWk rest day${if (restDaysPerWk == 1) "" else "s"}/wk). Enjoy your free time guilt-free!"
            isCapReached -> "You reached your ${capMin}m healthy daily limit. Stop here — passive flips & tomorrow's quick runs cover the rest."
            surplus >= 0L -> "Bond vault already covers a full bond (+${Formatters.formatGp(surplus)} buffer)! Do quick runs only if you genuinely enjoy them."
            suggested.isEmpty() -> "No ready runs fit your remaining time right now. Star a favorite guide in Explore or check back later."
            else -> "Adjusted for $restDaysPerWk rest day${if (restDaysPerWk == 1) "" else "s"}/wk minus ${Formatters.formatGp(passiveGp)} passive flips/day."
        }

        return DailyPlan(
            bondPrice = safeBond,
            rawDailyTargetGp = rawDaily,
            adjustedDailyTargetGp = adjustedDaily,
            activeDaysPerBond = activeDaysPerBond,
            passiveContributionGp = passiveGp,
            activeNeededGp = activeNeeded,
            remainingTodayGp = remainingGp,
            loggedTodayGp = loggedGp,
            loggedTodayMinutes = loggedMin,
            dailyCapMinutes = capMin,
            remainingMinutes = remainingMin,
            suggestedRuns = suggested,
            suggestedMinutes = planMin,
            suggestedGp = planGp,
            isTargetMet = isTargetMet,
            isTimeCapReached = isCapReached,
            runwayDays = runwayDays,
            surplusOrDeficitGp = surplus,
            headline = headline,
            guidance = guidance
        )
    }

    fun findClosestUnlocks(
        latestPrices: Map<Int, ItemPriceQuote>,
        avg1hPrices: Map<Int, ItemPriceQuote>,
        profile: PlayerProfile,
        settings: AppSettings,
        bondState: BondState,
        cooldownEndsMs: Map<String, Long>,
        nowMs: Long
    ): List<UnlockHint> {
        val candidates = BondCatalog.HERB_RUNS + BondCatalog.BIRDHOUSE_RUNS + BondCatalog.STANDALONE_ROUTINES
        val hints = ArrayList<UnlockHint>()
        for (def in candidates) {
            if (!profile.isMember && def.membersOnly) continue
            val missingSkills = def.reqSkills.entries.filter { (sk, req) -> profile.levelOf(sk) < req }
            if (missingSkills.size == 1) {
                val (sk, req) = missingSkills.first()
                val gap = req - profile.levelOf(sk)
                if (gap in 1..10) {
                    val ev = evaluateRoutine(def, latestPrices, avg1hPrices, profile, settings, bondState, cooldownEndsMs, nowMs)
                    if (ev.netProfitGp > 20_000L) {
                        hints.add(
                            UnlockHint(
                                routineTitle = def.shortTitle,
                                skill = sk,
                                levelsNeeded = gap,
                                targetLevel = req,
                                estimatedGpPerRun = ev.netProfitGp
                            )
                        )
                    }
                }
            }
        }
        return hints.sortedWith(compareBy<UnlockHint> { it.levelsNeeded }.thenByDescending { it.estimatedGpPerRun }).take(4)
    }
}

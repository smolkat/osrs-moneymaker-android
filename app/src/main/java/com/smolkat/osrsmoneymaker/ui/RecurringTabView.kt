package com.smolkat.osrsmoneymaker.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.smolkat.osrsmoneymaker.R
import com.smolkat.osrsmoneymaker.core.BondPlanner
import com.smolkat.osrsmoneymaker.core.ComputedMethod
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.RequirementClassifier
import com.smolkat.osrsmoneymaker.core.RoutineEval
import com.smolkat.osrsmoneymaker.core.RoutineFilter
import com.smolkat.osrsmoneymaker.core.RoutineKind
import com.smolkat.osrsmoneymaker.core.UnlockStatus
import com.smolkat.osrsmoneymaker.data.AppController
import java.util.Locale

class RecurringTabView(
    private val context: Context,
    private val controller: AppController,
    private val onRequestRebuild: () -> Unit
) {
    private var activeFilter: RoutineFilter = RoutineFilter.ALL
    private var showHerbTable: Boolean = false
    private val curatedCooldownLabels = ArrayList<Pair<String, TextView>>()
    private val mmgCooldownLabels = ArrayList<Triple<String, Double, TextView>>()

    fun build(p: Palette): View {
        curatedCooldownLabels.clear()
        mmgCooldownLabels.clear()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 14f)
            setPadding(pad, UiTheme.dp(context, 14f), pad, UiTheme.dp(context, 24f))
        }

        val now = System.currentTimeMillis()
        root.addView(UiTheme.label(context, "Recurring & Dailies", 22f, p.textPrimary, bold = true))
        root.addView(
            UiTheme.label(
                context,
                "Smart herb/birdhouse tiers, daily runs & cooldown timers linked straight to your Bond Vault.",
                12f,
                p.textSecondary
            ).apply { setPadding(0, UiTheme.dp(context, 2f), 0, UiTheme.dp(context, 10f)) }
        )

        // Filter chips
        val chipScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        RoutineFilter.entries.forEachIndexed { idx, f ->
            if (idx > 0) chipRow.addView(UiTheme.hSpace(context, 6f))
            chipRow.addView(
                UiTheme.filterPill(context, p, f.label, f == activeFilter) {
                    activeFilter = f
                    onRequestRebuild()
                }
            )
        }
        chipScroll.addView(chipRow)
        root.addView(chipScroll)
        root.addView(UiTheme.vSpace(context, 10f))

        // Expandable Live Herb Profit Rank comparison table
        if (activeFilter in listOf(RoutineFilter.ALL, RoutineFilter.READY, RoutineFilter.RECURRING)) {
            val herbRanks = controller.herbRankings(now)
            val bestUnlocked = herbRanks.firstOrNull { it.unlocked }
            val herbCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f)
            val herbHeader = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setOnClickListener {
                    showHerbTable = !showHerbTable
                    onRequestRebuild()
                }
            }
            herbHeader.addView(UiTheme.iconBadge(context, R.drawable.ic_leaf, p.profit, p.profitSoft, 32f, 17f, 10f))
            herbHeader.addView(UiTheme.hSpace(context, 10f))
            val hLeft = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            hLeft.addView(UiTheme.label(context, "Live Herb Profit Rank (${controller.bondState.herbPatches} patches)", 13.5f, p.textPrimary, bold = true))
            val subHerb = if (bestUnlocked != null) {
                "Best now: ${bestUnlocked.herbName} (${Formatters.formatGp(bestUnlocked.netProfitGp, showPlus = true)}/run)"
            } else {
                "Train to 32 Farming to unlock Ranarr runs"
            }
            hLeft.addView(UiTheme.label(context, subHerb, 11.5f, p.profit, tabular = true))
            herbHeader.addView(hLeft)
            herbHeader.addView(UiTheme.label(context, if (showHerbTable) "Hide ▲" else "Compare ▼", 11.5f, p.accent, bold = true))
            herbCard.addView(herbHeader)

            if (showHerbTable) {
                herbCard.addView(UiTheme.divider(context, p, 8f))
                herbRanks.forEachIndexed { idx, entry ->
                    if (idx > 0) herbCard.addView(UiTheme.vSpace(context, 5f))
                    val r = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val nameColor = if (entry.unlocked) p.textPrimary else p.textMuted
                    val multTag = if (kotlin.math.abs(entry.rateMultiplier - 1.0) > 0.005) {
                        String.format(Locale.US, " [%.2f×]", entry.rateMultiplier)
                    } else ""
                    r.addView(
                        UiTheme.label(context, "${entry.herbName} (FRM ${entry.farmingReq})$multTag", 12.5f, nameColor, bold = idx == 0 && entry.unlocked).apply {
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                    )
                    r.addView(
                        UiTheme.label(
                            context,
                            "${Formatters.formatGp(entry.netProfitGp, showPlus = true)} · ${Formatters.formatGp(entry.gpPerMin)}/m",
                            12f,
                            if (entry.netProfitGp >= 0L) p.profit else p.loss,
                            bold = true,
                            tabular = true
                        )
                    )
                    herbCard.addView(r)
                }
            }
            root.addView(herbCard)
            root.addView(UiTheme.vSpace(context, 12f))
        }

        // Section 1: Curated Dynamic Bond Routines
        val curated = controller.curatedRoutines(now).filter { ev ->
            when (activeFilter) {
                RoutineFilter.ALL -> true
                RoutineFilter.READY -> ev.unlocked && ev.isReady
                RoutineFilter.RECURRING -> ev.def.kind == RoutineKind.HOURLY || ev.def.kind == RoutineKind.MULTI_DAY
                RoutineFilter.DAILY -> ev.def.kind == RoutineKind.DAILY
                RoutineFilter.F2P -> !ev.def.membersOnly
                RoutineFilter.FAVORITES -> ev.def.id in controller.favorites
            }
        }

        if (curated.isNotEmpty()) {
            root.addView(UiTheme.sectionHeader(context, p, R.drawable.ic_tab_bonder, "CURATED BOND ROUTINES (${curated.size})"))
            root.addView(UiTheme.vSpace(context, 7f))
            for (ev in curated) {
                root.addView(curatedCard(ev, p))
                root.addView(UiTheme.vSpace(context, 8f))
            }
        }

        // Section 2: Additional Wiki Recurring Guides (deduplicated against curated)
        val extraMmg = controller.computedAll.filter { c ->
            c.method.kind == GuideKind.RECURRING &&
                !c.method.obsolete &&
                !BondPlanner.isSupersededRecurringTitle(c.method.title)
        }.filter { c ->
            val lastDone = controller.recurringDoneAt[c.method.id] ?: 0L
            val cdMs = (c.method.recurrenceHours * 3_600_000.0).toLong()
            val isReady = lastDone == 0L || cdMs == 0L || now >= lastDone + cdMs
            val unlocked = c.unlockStatus == UnlockStatus.UNLOCKED || c.unlockStatus == UnlockStatus.REC_MISSING
            when (activeFilter) {
                RoutineFilter.ALL -> true
                RoutineFilter.READY -> unlocked && isReady
                RoutineFilter.RECURRING -> c.method.recurrenceHours < 20.0
                RoutineFilter.DAILY -> c.method.recurrenceHours >= 20.0
                RoutineFilter.F2P -> !c.method.members
                RoutineFilter.FAVORITES -> c.method.id in controller.favorites
            }
        }.sortedByDescending { c ->
            val done = controller.recurringDoneAt[c.method.id] ?: 0L
            val cd = (c.method.recurrenceHours * 3_600_000.0).toLong()
            val ready = done == 0L || cd == 0L || now >= done + cd
            if (ready) c.netProfitPerRun + 1_000_000_000L else c.netProfitPerRun
        }

        if (extraMmg.isNotEmpty()) {
            root.addView(UiTheme.vSpace(context, 6f))
            root.addView(UiTheme.sectionHeader(context, p, R.drawable.ic_recurring, "MORE WIKI RECURRING GUIDES (${extraMmg.size})"))
            root.addView(UiTheme.vSpace(context, 7f))
            for (c in extraMmg) {
                root.addView(mmgRecurringCard(c, now, p))
                root.addView(UiTheme.vSpace(context, 8f))
            }
        }

        if (curated.isEmpty() && extraMmg.isEmpty()) {
            val empty = UiTheme.card(context, p, radiusDp = 14f, padDp = 16f)
            empty.addView(UiTheme.label(context, "No recurring routines match this filter right now.", 13f, p.textSecondary))
            root.addView(empty)
        }

        // Section 3: Closest Bond Upgrades
        val hints = controller.closestUnlocks(now)
        if (hints.isNotEmpty() && activeFilter == RoutineFilter.ALL) {
            root.addView(UiTheme.vSpace(context, 8f))
            root.addView(UiTheme.sectionHeader(context, p, R.drawable.ic_flame, "CLOSEST BOND UPGRADES"))
            root.addView(UiTheme.vSpace(context, 7f))
            val uCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f)
            hints.forEachIndexed { idx, h ->
                if (idx > 0) uCard.addView(UiTheme.divider(context, p, 6f))
                val r = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val emb = SkillEmblemView(context).apply {
                    configure(h.skill.shortName, h.skill.colorHex)
                    val sz = UiTheme.dp(context, 28f)
                    layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 9f) }
                }
                r.addView(emb)
                val l = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                l.addView(UiTheme.label(context, h.routineTitle, 13f, p.textPrimary, bold = true))
                l.addView(UiTheme.label(context, "+${h.levelsNeeded} ${h.skill.displayName} (lvl ${h.targetLevel})", 11.5f, p.warning))
                r.addView(l)
                r.addView(UiTheme.chip(context, "${Formatters.formatGp(h.estimatedGpPerRun)}/run", p.f2pSoft, p.f2p, sizeSp = 10.5f))
                uCard.addView(r)
            }
            root.addView(uCard)
        }

        return root
    }

    fun tickCooldowns() {
        val now = System.currentTimeMillis()
        for ((id, tv) in curatedCooldownLabels) {
            val rem = ((controller.curatedCooldownEnds[id] ?: 0L) - now).coerceAtLeast(0L)
            tv.text = if (rem <= 0L) "Ready now!" else Formatters.formatCountdownMillis(rem)
        }
        for ((id, hours, tv) in mmgCooldownLabels) {
            val lastDone = controller.recurringDoneAt[id] ?: 0L
            val cdMs = (hours * 3_600_000.0).toLong()
            val rem = if (lastDone > 0L && cdMs > 0L) (lastDone + cdMs) - now else 0L
            tv.text = "${Formatters.formatCooldownHours(hours)} • ${if (rem <= 0L) "Ready to run!" else Formatters.formatCountdownMillis(rem)}"
        }
    }

    private fun curatedCard(ev: RoutineEval, p: Palette): View {
        val card = UiTheme.card(context, p, radiusDp = 15f, padDp = 13f)
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconRes = when {
            ev.def.birdHouseTier -> R.drawable.ic_cat_collecting
            ev.def.kind == RoutineKind.HOURLY -> R.drawable.ic_leaf
            ev.def.kind == RoutineKind.DAILY -> R.drawable.ic_recurring
            ev.def.kind == RoutineKind.MULTI_DAY -> R.drawable.ic_cat_processing
            else -> R.drawable.ic_coin
        }
        val iconColor = when {
            ev.def.birdHouseTier -> p.warning
            ev.def.kind == RoutineKind.HOURLY -> p.profit
            ev.def.kind == RoutineKind.DAILY -> p.f2p
            ev.def.kind == RoutineKind.MULTI_DAY -> p.p2p
            else -> p.warning
        }
        top.addView(UiTheme.iconBadge(context, iconRes, iconColor, UiTheme.withAlpha(iconColor, 0x20), 34f, 18f, 10f))
        top.addView(UiTheme.hSpace(context, 10f))

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiTheme.label(context, ev.def.title, 14f, p.textPrimary, bold = true, maxLines = 2))
        val meta = buildString {
            append(ev.def.kind.label)
            append(" · ~")
            append(Formatters.formatDurationMinutes(ev.effectiveActiveMinutes))
            if (ev.def.cooldownHours > 0.0) append(" · ${Formatters.formatCooldownHours(ev.def.cooldownHours)}")
            if (ev.variantLabel.isNotEmpty()) append(" · ${ev.variantLabel}")
        }
        titleCol.addView(UiTheme.label(context, meta, 11f, p.textMuted, tabular = true))
        top.addView(titleCol)

        val isFav = ev.def.id in controller.favorites
        top.addView(
            ImageView(context).apply {
                setImageResource(if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
                setColorFilter(if (isFav) p.accent else p.textMuted)
                val sz = UiTheme.dp(context, 28f)
                val pd = UiTheme.dp(context, 4f)
                setPadding(pd, pd, pd, pd)
                layoutParams = LinearLayout.LayoutParams(sz, sz)
                setOnClickListener { controller.toggleFavorite(ev.def.id) }
            }
        )
        card.addView(top)
        card.addView(UiTheme.vSpace(context, 8f))

        val badges = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addB(txt: String, bg: Int, fg: Int) {
            badges.addView(UiTheme.chip(context, txt, bg, fg, sizeSp = 10.5f, padH = 7f, padV = 3f))
            badges.addView(UiTheme.hSpace(context, 5f))
        }
        addB(
            Formatters.formatGp(ev.netProfitGp, showPlus = ev.netProfitGp > 0L),
            if (ev.netProfitGp >= 0L) p.profitSoft else p.lossSoft,
            if (ev.netProfitGp >= 0L) p.profit else p.loss
        )
        addB("${Formatters.formatGp(ev.gpPerActiveMin)}/m", p.accentSoft, p.accent)
        addB(if (ev.def.membersOnly) "P2P" else "F2P", if (ev.def.membersOnly) p.p2pSoft else p.f2pSoft, if (ev.def.membersOnly) p.p2p else p.f2p)
        if (!ev.unlocked) {
            addB(ev.missingReqs, p.warningSoft, p.warning)
        } else if (ev.hasCustomRate) {
            addB(String.format(Locale.US, "%.2f×", ev.rateMultiplier), p.accentSoft, p.accent)
        }
        card.addView(badges)

        if (ev.unlocked && ev.def.cooldownHours > 0.0) {
            val cdMs = (ev.def.cooldownHours * 3_600_000.0).toLong()
            val frac = if (ev.isReady) 1f else (1f - ev.cooldownRemainingMs.toFloat() / cdMs.toFloat()).coerceIn(0f, 1f)
            card.addView(
                ProgressPillBar(context).apply {
                    setState(frac, if (ev.isReady) p.profit else p.warning, p.surfaceAlt)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 6f)).apply {
                        topMargin = UiTheme.dp(context, 8f)
                    }
                }
            )
            val cdTv = UiTheme.label(
                context,
                if (ev.isReady) "Ready now!" else Formatters.formatCountdownMillis(ev.cooldownRemainingMs),
                11f,
                if (ev.isReady) p.profit else p.warning,
                bold = true,
                tabular = true
            ).apply { setPadding(0, UiTheme.dp(context, 4f), 0, 0) }
            curatedCooldownLabels.add(ev.def.id to cdTv)
            card.addView(cdTv)
        }

        card.addView(UiTheme.vSpace(context, 5f))
        card.addView(
            UiTheme.label(
                context,
                "Tax: -${Formatters.formatGp(ev.geTaxGp)} · In: ${Formatters.formatGp(ev.inputCostGp)} · Out: ${Formatters.formatGp(ev.grossOutGp)}",
                11f,
                p.textMuted,
                tabular = true
            )
        )

        card.addView(UiTheme.vSpace(context, 8f))
        val btns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        if (ev.unlocked) {
            btns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_play, "Start", p.accentText, p.accent, sizeSp = 11.5f) {
                    controller.startRoutineTimer(ev)
                }
            )
            btns.addView(UiTheme.hSpace(context, 6f))
            btns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_check, "Log", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                    controller.logRoutineNow(ev)
                }
            )
            btns.addView(UiTheme.hSpace(context, 6f))
        }
        btns.addView(
            UiTheme.iconPillButton(
                context, p, R.drawable.ic_tune,
                if (ev.hasCustomRate) "Rate *" else "Rate",
                if (ev.hasCustomRate) p.accent else p.textSecondary,
                if (ev.hasCustomRate) p.accentSoft else p.surfaceAlt,
                if (ev.hasCustomRate) p.accent else p.stroke,
                sizeSp = 11.5f
            ) {
                BonderDialogs.showRateEditor(context, controller, p, ev)
            }
        )
        if (ev.unlocked && !ev.isReady) {
            btns.addView(UiTheme.hSpace(context, 6f))
            btns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_refresh, "Reset", p.textMuted, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                    controller.clearCuratedCooldown(ev.def.id)
                }
            )
        }
        card.addView(btns)
        return card
    }

    private fun mmgRecurringCard(c: ComputedMethod, now: Long, p: Palette): View {
        val m = c.method
        val lastDone = controller.recurringDoneAt[m.id] ?: 0L
        val cdMillis = (m.recurrenceHours * 3_600_000.0).toLong()
        val remaining = if (lastDone > 0L && cdMillis > 0L) (lastDone + cdMillis) - now else 0L
        val isReady = remaining <= 0L

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.rippleBg(context, p.surface, p.ripple, 15f, p.stroke, 1f)
            val pd = UiTheme.dp(context, 12f)
            setPadding(pd, pd, pd, pd)
            setOnClickListener { MethodDetailDialog.show(context, controller, p, m.id) }
        }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val left = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = UiTheme.dp(context, 8f)
            }
        }
        left.addView(UiTheme.label(context, m.title, 13.5f, p.textPrimary, bold = true, maxLines = 2))
        left.addView(
            UiTheme.label(
                context,
                "${Formatters.formatGp(c.netProfitPerRun)}/run · ${Formatters.formatGp(c.effectiveProfitPerHour)} eff/hr · ${Formatters.formatDurationMinutes(m.activityMinutes)}",
                11f,
                p.profit,
                tabular = true
            ).apply { setPadding(0, UiTheme.dp(context, 3f), 0, 0) }
        )
        top.addView(left)
        top.addView(
            if (isReady) {
                UiTheme.iconPillButton(context, p, R.drawable.ic_check, "Done", p.accentText, p.accent, sizeSp = 11.5f) {
                    controller.markRecurringDone(m.id)
                }
            } else {
                UiTheme.iconPillButton(context, p, R.drawable.ic_refresh, "Reset", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                    controller.clearRecurringDone(m.id)
                }
            }
        )
        card.addView(top)

        val badges = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiTheme.dp(context, 7f)
            }
        }
        fun addB(txt: String, bg: Int, fg: Int) {
            badges.addView(UiTheme.chip(context, txt, bg, fg, sizeSp = 10f, padH = 7f, padV = 3f))
            badges.addView(UiTheme.hSpace(context, 5f))
        }
        addB(if (m.members) "P2P" else "F2P", if (m.members) p.p2pSoft else p.f2pSoft, if (m.members) p.p2p else p.f2p)
        val uColor = when (c.unlockStatus) {
            UnlockStatus.UNLOCKED -> p.profit
            UnlockStatus.REC_MISSING -> p.f2p
            UnlockStatus.ALMOST_THERE -> p.warning
            UnlockStatus.LOCKED -> p.loss
        }
        val uText = when {
            c.unlockStatus == UnlockStatus.LOCKED && c.missingRequired.isNotEmpty() -> {
                val g = c.missingRequired.first()
                "${g.skill.shortName} ${g.current}/${g.required}"
            }
            c.unlockStatus == UnlockStatus.ALMOST_THERE && c.missingRequired.isNotEmpty() -> {
                val g = c.missingRequired.first()
                "+${g.deficit} ${g.skill.shortName}"
            }
            else -> c.unlockStatus.label
        }
        addB(uText, UiTheme.withAlpha(uColor, 0x20), uColor)
        val qCnt = RequirementClassifier.countRequiredQuests(m.quests)
        if (qCnt > 0) addB(if (qCnt == 1) "QUEST" else "$qCnt Q", p.warningSoft, p.warning)
        card.addView(badges)

        if (cdMillis > 0L) {
            val frac = if (isReady) 1f else (1f - remaining.toFloat() / cdMillis.toFloat()).coerceIn(0f, 1f)
            card.addView(
                ProgressPillBar(context).apply {
                    setState(frac, if (isReady) p.profit else p.warning, p.surfaceAlt)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 6f)).apply {
                        topMargin = UiTheme.dp(context, 8f)
                    }
                }
            )
            val tv = UiTheme.label(
                context,
                "${Formatters.formatCooldownHours(m.recurrenceHours)} • ${if (isReady) "Ready to run!" else Formatters.formatCountdownMillis(remaining)}",
                11f,
                if (isReady) p.profit else p.warning,
                bold = true,
                tabular = true
            ).apply { setPadding(0, UiTheme.dp(context, 4f), 0, 0) }
            mmgCooldownLabels.add(Triple(m.id, m.recurrenceHours, tv))
            card.addView(tv)
        }
        return card
    }
}

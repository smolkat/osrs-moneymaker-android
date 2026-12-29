package com.smolkat.osrsmoneymaker.ui

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.smolkat.osrsmoneymaker.R
import com.smolkat.osrsmoneymaker.core.BondCatalog
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.RoutineEval
import com.smolkat.osrsmoneymaker.core.RoutineKind
import com.smolkat.osrsmoneymaker.data.AppController
import java.util.Locale

class BonderTabView(
    private val context: Context,
    private val controller: AppController,
    private val onSwitchToRecurring: () -> Unit,
    private val onSwitchToMarket: () -> Unit
) {
    private var timerTextView: TextView? = null
    private var timerBarView: BudgetBarView? = null

    fun build(p: Palette): View {
        timerTextView = null
        timerBarView = null

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 14f)
            setPadding(pad, UiTheme.dp(context, 14f), pad, UiTheme.dp(context, 24f))
        }

        val now = System.currentTimeMillis()
        val profile = controller.profile
        val bs = controller.bondState
        val bond = controller.bondAnalysis()
        val plan = controller.dailyPlan(now)
        val stats = controller.dailyStats
        val session = controller.activeSession

        // Header
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hdrLeft.addView(UiTheme.label(context, "Bond Planner", 22f, p.textPrimary, bold = true))
        val syncTxt = when {
            controller.isRefreshingPrices -> "Syncing live GE prices..."
            controller.pricesUpdatedAt > 0L -> "● Live GE ${Formatters.formatRelativeAge(controller.pricesUpdatedAt)}"
            else -> "○ Offline baseline prices"
        }
        hdrLeft.addView(
            UiTheme.label(
                context,
                syncTxt,
                11.5f,
                if (controller.pricesUpdatedAt > 0L) p.profit else p.textMuted,
                tabular = true
            )
        )
        hdr.addView(hdrLeft)
        hdr.addView(
            UiTheme.iconButton(context, p, R.drawable.ic_refresh, p.accent) {
                controller.refreshLivePrices()
            }
        )
        root.addView(hdr)
        root.addView(UiTheme.vSpace(context, 12f))

        // Bond Buy Alert Banner (if triggered!)
        if (controller.isBondAlertHit()) {
            val alertCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f, fill = p.profitSoft, borderColor = p.profit)
            val aRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            aRow.addView(UiTheme.iconBadge(context, R.drawable.ic_bell, p.profit, UiTheme.withAlpha(p.profit, 0x26), 30f, 16f, 9f))
            aRow.addView(UiTheme.hSpace(context, 10f))
            val aTxt = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            aTxt.addView(UiTheme.label(context, "Bond Buy Alert Hit!", 13f, p.profit, bold = true))
            aTxt.addView(
                UiTheme.label(
                    context,
                    "Live ${Formatters.formatGp(bond.midPrice)} ≤ target ${Formatters.formatGp(bs.bondBuyAlertGp)}",
                    11.5f,
                    p.textSecondary,
                    tabular = true
                )
            )
            aRow.addView(aTxt)
            aRow.addView(
                UiTheme.label(context, "Market ›", 12f, p.profit, bold = true).apply {
                    setOnClickListener { onSwitchToMarket() }
                }
            )
            alertCard.addView(aRow)
            root.addView(alertCard)
            root.addView(UiTheme.vSpace(context, 10f))
        }

        // 1. Hero Bond Runway Card
        val heroCard = UiTheme.card(context, p, radiusDp = 18f, padDp = 16f)
        val heroRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pct = if (plan.bondPrice > 0L) (bs.vaultGp.toFloat() / plan.bondPrice.toFloat()).coerceIn(0f, 1f) else 0f
        val ring = BondRingView(context).apply {
            progress = pct
            trackColor = p.surfaceAlt
            ringColor = if (pct >= 1f) p.profit else p.accent
            textColor = p.textPrimary
            subTextColor = p.textMuted
            centerText = "${(pct * 100f).toInt()}%"
            subText = if (pct >= 1f) "ready!" else "of bond"
            layoutParams = LinearLayout.LayoutParams(UiTheme.dp(context, 92f), UiTheme.dp(context, 92f))
        }
        heroRow.addView(ring)
        heroRow.addView(UiTheme.hSpace(context, 14f))

        val heroInfo = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val modeLabel = if (!profile.isMember) "FIRST BOND LAUNCH" else "BOND RUNWAY"
        heroInfo.addView(UiTheme.sectionHeader(context, p, R.drawable.ic_tab_bonder, modeLabel))
        heroInfo.addView(UiTheme.vSpace(context, 3f))
        heroInfo.addView(
            UiTheme.label(
                context,
                "${Formatters.formatGp(bs.vaultGp)} / ${Formatters.formatGp(plan.bondPrice)}",
                19.5f,
                p.textPrimary,
                bold = true,
                tabular = true,
                maxLines = 1
            )
        )
        val runwayStr = String.format(Locale.US, "%.1f days covered", plan.runwayDays)
        val subLine = if (profile.isMember) {
            "$runwayStr · ${bs.membershipDaysLeft}d left"
        } else {
            val need = (plan.bondPrice - bs.vaultGp).coerceAtLeast(0L)
            if (need == 0L) "Ready to redeem your first bond!" else "${Formatters.formatGp(need)} to first bond"
        }
        heroInfo.addView(UiTheme.label(context, subLine, 12f, p.textSecondary, tabular = true))
        heroInfo.addView(UiTheme.vSpace(context, 9f))

        val actionRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        if (bs.vaultGp >= plan.bondPrice) {
            actionRow.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_check, "Redeem Bond", p.accentText, p.profit, sizeSp = 11.5f) {
                    controller.redeemBondFromVault()
                }
            )
        } else {
            actionRow.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_plus, "Log GP", p.accentText, p.accent, sizeSp = 11.5f) {
                    BonderDialogs.showGpInput(context, p, "Log Earned GP", "e.g. 250k or 1.2m", "") { gp ->
                        controller.logManualProfit("Manual GP Log", gp, 0.0, isPassive = true)
                    }
                }
            )
        }
        actionRow.addView(UiTheme.hSpace(context, 7f))
        actionRow.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_coin, "Set Vault", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                BonderDialogs.showGpInput(
                    context, p, "Bond Vault GP", "e.g. 4.5m", Formatters.formatGpExact(bs.vaultGp).replace(" gp", "")
                ) { gp ->
                    controller.updateBondState { it.copy(vaultGp = gp) }
                }
            }
        )
        heroInfo.addView(actionRow)
        heroRow.addView(heroInfo)
        heroCard.addView(heroRow)

        heroCard.addView(UiTheme.divider(context, p, 10f))
        val metricsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        metricsRow.addView(miniStat("Live Bond", Formatters.formatGp(bond.midPrice), p.textPrimary, p))
        metricsRow.addView(miniStat("Adj. Daily", Formatters.formatGp(plan.adjustedDailyTargetGp), p.accent, p))
        metricsRow.addView(
            miniStat(
                "Timing",
                if (bond.scoreTone > 0) "Buy" else if (bond.scoreTone < 0) "High" else "Fair",
                if (bond.scoreTone > 0) p.profit else if (bond.scoreTone < 0) p.warning else p.f2p,
                p
            )
        )
        heroCard.addView(metricsRow)
        root.addView(heroCard)
        root.addView(UiTheme.vSpace(context, 12f))

        // 2. Active Run Timer Banner
        if (session != null) {
            val sCard = UiTheme.card(context, p, radiusDp = 16f, padDp = 14f, fill = p.accentSoft, borderColor = p.accent)
            val sTop = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            sTop.addView(UiTheme.iconBadge(context, R.drawable.ic_timer, p.accent, UiTheme.withAlpha(p.accent, 0x26), 34f, 18f, 10f))
            sTop.addView(UiTheme.hSpace(context, 10f))
            val sTitleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            sTitleCol.addView(UiTheme.label(context, "ACTIVE SESSION", 10f, p.accent, bold = true))
            sTitleCol.addView(
                UiTheme.label(context, "${session.title} (~${Formatters.formatGp(session.estimatedGp)})", 14.5f, p.textPrimary, bold = true, maxLines = 1)
            )
            sTop.addView(sTitleCol)
            val tView = UiTheme.label(
                context, OsrsMath.formatTimerMmSs(session.remainingMs(now)), 21f, p.accent, bold = true, tabular = true
            )
            timerTextView = tView
            sTop.addView(tView)
            sCard.addView(sTop)
            sCard.addView(UiTheme.vSpace(context, 8f))
            val bView = BudgetBarView(context).apply {
                primaryRatio = session.progress(now)
                primaryColor = p.accent
                trackColor = p.surfaceAlt
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 8f))
            }
            timerBarView = bView
            sCard.addView(bView)
            if (bs.wellness.eyeBreakTips) {
                sCard.addView(UiTheme.vSpace(context, 6f))
                val tip = BondCatalog.WELLNESS_TIPS[(stats.breaksTaken + session.title.length) % BondCatalog.WELLNESS_TIPS.size]
                sCard.addView(UiTheme.label(context, tip, 11.5f, p.textSecondary))
            }
            sCard.addView(UiTheme.vSpace(context, 10f))
            val sBtns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            sBtns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_check, "Complete + Log", p.accentText, p.profit, sizeSp = 12f) {
                    controller.completeActiveSession()
                }
            )
            sBtns.addView(UiTheme.hSpace(context, 8f))
            sBtns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_stop, "Cancel", p.textSecondary, p.surface, p.stroke, sizeSp = 12f) {
                    controller.cancelActiveSession()
                }
            )
            sCard.addView(sBtns)
            root.addView(sCard)
            root.addView(UiTheme.vSpace(context, 12f))
        }

        // 3. Healthy Daily Status & Budget Card
        val statusBg = if (plan.isTargetMet) p.profitSoft else if (plan.isTimeCapReached) p.warningSoft else p.surface
        val statusAccent = if (plan.isTargetMet) p.profit else if (plan.isTimeCapReached) p.warning else p.accent
        val statusCard = UiTheme.card(context, p, radiusDp = 16f, padDp = 14f, fill = statusBg, borderColor = if (plan.isTargetMet) p.profit else p.stroke)
        val badgeTxt = when {
            plan.isTargetMet -> "BALANCED DAY COMPLETE"
            plan.isTimeCapReached -> "HEALTHY CAP HIT"
            else -> "TODAY'S PLAN · ${plan.activeDaysPerBond} ACTIVE DAYS/BOND"
        }
        statusCard.addView(UiTheme.sectionHeader(context, p, if (plan.isTargetMet) R.drawable.ic_check else R.drawable.ic_flame, badgeTxt, statusAccent))
        statusCard.addView(UiTheme.vSpace(context, 4f))
        statusCard.addView(UiTheme.label(context, plan.headline, 18f, p.textPrimary, bold = true, tabular = true))
        statusCard.addView(UiTheme.vSpace(context, 4f))
        statusCard.addView(UiTheme.label(context, plan.guidance, 12.5f, p.textSecondary))
        statusCard.addView(UiTheme.vSpace(context, 10f))

        val gpTotalTarget = plan.adjustedDailyTargetGp.coerceAtLeast(1L).toFloat()
        val activeRatio = (plan.loggedTodayGp.toFloat() / gpTotalTarget).coerceIn(0f, 1f)
        val passiveRatio = (plan.passiveContributionGp.toFloat() / gpTotalTarget).coerceIn(0f, 1f)
        statusCard.addView(
            rowLabel(
                "Bond Share Today",
                "${Formatters.formatGp(plan.loggedTodayGp + plan.passiveContributionGp)} / ${Formatters.formatGp(plan.adjustedDailyTargetGp)}",
                p
            )
        )
        statusCard.addView(UiTheme.vSpace(context, 4f))
        statusCard.addView(
            BudgetBarView(context).apply {
                primaryRatio = activeRatio
                secondaryRatio = passiveRatio
                primaryColor = p.profit
                secondaryColor = p.f2p
                trackColor = UiTheme.withAlpha(p.stroke, 0x99)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 8f))
            }
        )
        statusCard.addView(UiTheme.vSpace(context, 8f))

        val capRatio = (plan.loggedTodayMinutes / plan.dailyCapMinutes.toDouble()).toFloat().coerceIn(0f, 1f)
        statusCard.addView(
            rowLabel(
                "Active Play Cap",
                "${Formatters.formatDurationMinutes(plan.loggedTodayMinutes)} / ${plan.dailyCapMinutes}m",
                p
            )
        )
        statusCard.addView(UiTheme.vSpace(context, 4f))
        statusCard.addView(
            BudgetBarView(context).apply {
                primaryRatio = capRatio
                primaryColor = if (capRatio >= 1f) p.warning else p.accent
                trackColor = UiTheme.withAlpha(p.stroke, 0x99)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 8f))
            }
        )
        root.addView(statusCard)
        root.addView(UiTheme.vSpace(context, 14f))

        // 4. Shortest Path Today
        val planHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        planHeader.addView(
            UiTheme.label(context, "Shortest Path Today", 15.5f, p.textPrimary, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        planHeader.addView(
            UiTheme.label(context, "All Routines ›", 12.5f, p.accent, bold = true).apply {
                setOnClickListener { onSwitchToRecurring() }
            }
        )
        root.addView(planHeader)
        root.addView(UiTheme.vSpace(context, 8f))

        if (plan.suggestedRuns.isEmpty()) {
            val emptyCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 14f)
            val msg = when {
                plan.isTargetMet -> "Nothing left to do today! Rest up, enjoy real life, and let your crops/birdhouses grow."
                plan.isTimeCapReached -> "Healthy daily time cap reached. Close OSRS and pick up tomorrow."
                else -> "Your unlocked routines are on cooldown. Check back later or explore passive flips in Market!"
            }
            emptyCard.addView(UiTheme.label(context, msg, 13f, p.textSecondary))
            root.addView(emptyCard)
        } else {
            for (ev in plan.suggestedRuns) {
                root.addView(quickPlanCard(ev, p))
                root.addView(UiTheme.vSpace(context, 8f))
            }
        }

        // 5. Gentle Wellness Strip
        root.addView(UiTheme.vSpace(context, 6f))
        val wCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 13f)
        val wTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        wTop.addView(UiTheme.iconBadge(context, R.drawable.ic_heart, p.profit, p.profitSoft, 32f, 16f, 10f))
        wTop.addView(UiTheme.hSpace(context, 10f))
        val wInfo = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val quietNow = OsrsMath.isMinuteQuiet(OsrsMath.minuteOfDay(now), bs.wellness)
        wInfo.addView(
            UiTheme.label(
                context,
                "Balanced Streak: ${bs.balancedStreakDays}d · Breaks: ${stats.breaksTaken}",
                13f,
                p.textPrimary,
                bold = true,
                tabular = true
            )
        )
        wInfo.addView(
            UiTheme.label(
                context,
                if (quietNow) "Quiet hours active — reminders paused"
                else "Alerts ${OsrsMath.formatMinuteOfDay(bs.wellness.wakeStartMinutes)}–${OsrsMath.formatMinuteOfDay(bs.wellness.wakeEndMinutes)}",
                11.5f,
                p.textMuted
            )
        )
        wTop.addView(wInfo)
        wTop.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_plus, "Break", p.profit, p.profitSoft, sizeSp = 11.5f) {
                controller.logBreakTaken()
            }
        )
        wCard.addView(wTop)
        root.addView(wCard)

        // 6. Recent Ledger (tap any row to remove/undo)
        val recent = controller.ledger.take(8)
        if (recent.isNotEmpty()) {
            root.addView(UiTheme.vSpace(context, 14f))
            val lHdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            lHdr.addView(
                UiTheme.label(context, "Recent Activity", 15f, p.textPrimary, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            lHdr.addView(UiTheme.label(context, "Tap row to undo", 11f, p.textMuted))
            root.addView(lHdr)
            root.addView(UiTheme.vSpace(context, 6f))
            val lCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f)
            recent.forEachIndexed { idx, entry ->
                if (idx > 0) lCard.addView(UiTheme.divider(context, p, 7f))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    setOnClickListener {
                        val dlgTheme = if (p.isLight) android.R.style.Theme_Material_Light_Dialog_Alert
                        else android.R.style.Theme_Material_Dialog_Alert
                        AlertDialog.Builder(context, dlgTheme)
                            .setTitle("Remove entry?")
                            .setMessage("Remove \"${entry.label}\" (${Formatters.formatGp(entry.gp, showPlus = true)}) and reverse its Bond Vault balance?")
                            .setPositiveButton("Remove") { _, _ -> controller.deleteLedgerEntry(entry) }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
                val iconRes = if (entry.gp < 0L) R.drawable.ic_tab_bonder else if (entry.isPassive) R.drawable.ic_tab_market else R.drawable.ic_coin
                val iconTint = if (entry.gp < 0L) p.warning else if (entry.isPassive) p.f2p else p.profit
                row.addView(
                    ImageView(context).apply {
                        setImageResource(iconRes)
                        setColorFilter(iconTint)
                        val sz = UiTheme.dp(context, 16f)
                        layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 9f) }
                    }
                )
                val left = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                left.addView(UiTheme.label(context, entry.label, 13f, p.textPrimary, bold = true, maxLines = 1))
                val meta = if (entry.isPassive) "Passive / Market" else "${Formatters.formatDurationMinutes(entry.minutes)} active"
                left.addView(UiTheme.label(context, meta, 11f, p.textMuted))
                row.addView(left)
                row.addView(
                    UiTheme.label(
                        context,
                        Formatters.formatGp(entry.gp, showPlus = entry.gp > 0L),
                        13.5f,
                        if (entry.gp >= 0L) p.profit else p.loss,
                        bold = true,
                        tabular = true
                    )
                )
                lCard.addView(row)
            }
            root.addView(lCard)
        }

        return root
    }

    fun tickSessionUi() {
        val s = controller.activeSession ?: return
        val now = System.currentTimeMillis()
        timerTextView?.text = OsrsMath.formatTimerMmSs(s.remainingMs(now))
        timerBarView?.primaryRatio = s.progress(now)
    }

    private fun quickPlanCard(ev: RoutineEval, p: Palette): View {
        val card = UiTheme.card(context, p, radiusDp = 15f, padDp = 12f)
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconRes = when {
            ev.def.birdHouseTier -> R.drawable.ic_cat_collecting
            ev.def.kind == RoutineKind.HOURLY -> R.drawable.ic_leaf
            ev.def.kind == RoutineKind.DAILY -> R.drawable.ic_recurring
            ev.def.kind == RoutineKind.MULTI_DAY -> R.drawable.ic_cat_processing
            ev.def.kind == RoutineKind.F2P_SESSION -> R.drawable.ic_coin
            ev.def.kind == RoutineKind.HOURLY_MMG -> R.drawable.ic_cat_misc
            else -> R.drawable.ic_coin
        }
        val iconColor = when {
            ev.def.birdHouseTier -> p.warning
            ev.def.kind == RoutineKind.HOURLY -> p.profit
            ev.def.kind == RoutineKind.DAILY -> p.f2p
            ev.def.kind == RoutineKind.MULTI_DAY -> p.p2p
            ev.def.kind == RoutineKind.F2P_SESSION -> p.warning
            ev.def.kind == RoutineKind.HOURLY_MMG -> p.accent
            else -> p.accent
        }
        top.addView(UiTheme.iconBadge(context, iconRes, iconColor, UiTheme.withAlpha(iconColor, 0x22), 34f, 18f, 10f))
        top.addView(UiTheme.hSpace(context, 10f))
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        info.addView(UiTheme.label(context, ev.def.title, 13.5f, p.textPrimary, bold = true, maxLines = 1))
        info.addView(
            UiTheme.label(
                context,
                "~${Formatters.formatDurationMinutes(ev.effectiveActiveMinutes)} · ${Formatters.formatGp(ev.gpPerActiveMin)}/m${if (ev.hasCustomRate) String.format(Locale.US, " · %.2f×", ev.rateMultiplier) else if (ev.variantLabel.isNotEmpty()) " · ${ev.variantLabel}" else ""}",
                11.5f,
                p.textMuted,
                tabular = true,
                maxLines = 1
            )
        )
        top.addView(info)
        top.addView(UiTheme.hSpace(context, 6f))
        top.addView(UiTheme.chip(context, Formatters.formatGp(ev.netProfitGp, showPlus = ev.netProfitGp > 0L), p.profitSoft, p.profit, sizeSp = 11.5f))
        card.addView(top)
        card.addView(UiTheme.vSpace(context, 9f))

        val btns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_play, "Start", p.accentText, p.accent, sizeSp = 11.5f) {
                controller.startRoutineTimer(ev)
            }
        )
        btns.addView(UiTheme.hSpace(context, 7f))
        btns.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_check, "Log", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                controller.logRoutineNow(ev)
            }
        )
        btns.addView(UiTheme.hSpace(context, 7f))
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
        card.addView(btns)
        return card
    }

    private fun miniStat(label: String, value: String, color: Int, p: Palette): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiTheme.label(context, label, 10.5f, p.textMuted))
            addView(UiTheme.label(context, value, 14.5f, color, bold = true, tabular = true))
        }
    }

    private fun rowLabel(left: String, right: String, p: Palette): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(
                UiTheme.label(context, left, 11.5f, p.textSecondary, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            addView(UiTheme.label(context, right, 11.5f, p.textPrimary, bold = true, tabular = true))
        }
    }
}

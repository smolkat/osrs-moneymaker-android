package com.smolkat.osrsmoneymaker.ui

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.smolkat.osrsmoneymaker.R
import com.smolkat.osrsmoneymaker.core.FlipCandidateEval
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.data.AppController
import java.util.Locale

class MarketTabView(
    private val context: Context,
    private val controller: AppController,
    private val onRequestRebuild: () -> Unit
) {
    private var showOnlySafe: Boolean = true
    private var activeCategory: String = "All"
    private var flipQuery: String = ""
    private val limitLabels = ArrayList<Pair<Int, TextView>>()
    private var flipsContainer: LinearLayout? = null
    private var currentPalette: Palette? = null

    fun build(p: Palette): View {
        limitLabels.clear()
        currentPalette = p
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 14f)
            setPadding(pad, UiTheme.dp(context, 14f), pad, UiTheme.dp(context, 24f))
        }

        val bond = controller.bondAnalysis()
        val bs = controller.bondState

        // Header
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hdrLeft.addView(UiTheme.label(context, "Bond Market", 22f, p.textPrimary, bold = true))
        hdrLeft.addView(UiTheme.label(context, "Live Old School Bond timing & passive GE flips.", 12f, p.textSecondary))
        hdr.addView(hdrLeft)
        hdr.addView(
            UiTheme.iconButton(context, p, R.drawable.ic_refresh, p.accent) {
                controller.refreshLivePrices()
            }
        )
        root.addView(hdr)
        root.addView(UiTheme.vSpace(context, 12f))

        // 1. Live Old School Bond Timing Advisor Card
        val bCard = UiTheme.card(context, p, radiusDp = 18f, padDp = 14f)
        val bTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bLeft.addView(UiTheme.sectionHeader(context, p, R.drawable.ic_tab_bonder, "OLD SCHOOL BOND · 0% TAX"))
        bLeft.addView(UiTheme.vSpace(context, 3f))
        bLeft.addView(UiTheme.label(context, Formatters.formatGpExact(bond.midPrice), 21f, p.textPrimary, bold = true, tabular = true))
        bLeft.addView(
            UiTheme.label(
                context,
                "Buy ${Formatters.formatGp(bond.instantBuy)} · Sell ${Formatters.formatGp(bond.instantSell)} · 24h ${Formatters.formatGp(bond.avg24h)}",
                11.5f,
                p.textMuted,
                tabular = true
            )
        )
        bTop.addView(bLeft)
        val toneFg = when {
            bond.scoreTone > 0 -> p.profit
            bond.scoreTone < 0 -> p.warning
            else -> p.f2p
        }
        val toneBg = when {
            bond.scoreTone > 0 -> p.profitSoft
            bond.scoreTone < 0 -> p.warningSoft
            else -> p.f2pSoft
        }
        bTop.addView(UiTheme.chip(context, bond.verdict, toneBg, toneFg, sizeSp = 10.5f))
        bCard.addView(bTop)
        bCard.addView(UiTheme.vSpace(context, 10f))

        val chart = BondPriceChartView(context).apply {
            points = bond.points
            anomalyIndices = bond.anomalyIndices
            fairLow = bond.fairLow.toDouble()
            fairHigh = bond.fairHigh.toDouble()
            lineColor = toneFg
            bandColor = UiTheme.withAlpha(p.accent, 0x20)
            gridColor = UiTheme.withAlpha(p.textMuted, 0x44)
            anomalyColor = p.loss
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 132f))
        }
        bCard.addView(chart)
        bCard.addView(UiTheme.vSpace(context, 8f))

        val taRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        taRow.addView(metricCell("Range", "${Formatters.formatGp(bond.rangeLow)}–${Formatters.formatGp(bond.rangeHigh)}", p.textPrimary, p))
        taRow.addView(metricCell("RSI-14", String.format(Locale.US, "%.0f", bond.rsi14), if (bond.rsi14 < 38) p.profit else if (bond.rsi14 > 65) p.warning else p.textPrimary, p))
        taRow.addView(metricCell("Z-Score", String.format(Locale.US, "%.1f", bond.modifiedZScore), if (bond.isAnomaly) p.loss else p.textPrimary, p))
        taRow.addView(metricCell("Trend", String.format(Locale.US, "%+.1f%%", bond.trendSlopePct), if (bond.trendSlopePct <= 0) p.profit else p.warning, p))
        bCard.addView(taRow)
        bCard.addView(UiTheme.vSpace(context, 8f))
        bCard.addView(UiTheme.label(context, bond.advice, 12.5f, p.textSecondary))
        bCard.addView(UiTheme.vSpace(context, 10f))

        val bBtns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val canRedeem = bs.vaultGp >= bond.midPrice
        bBtns.addView(
            UiTheme.iconPillButton(
                context, p, R.drawable.ic_check,
                if (canRedeem) "Redeem Bond (+14d)" else "Need ${Formatters.formatGp(bond.midPrice - bs.vaultGp)}",
                if (canRedeem) p.accentText else p.textMuted,
                if (canRedeem) p.profit else p.surfaceAlt,
                if (canRedeem) p.profit else p.stroke,
                sizeSp = 11.5f
            ) {
                controller.redeemBondFromVault()
            }
        )
        bBtns.addView(UiTheme.hSpace(context, 8f))
        val alertHit = controller.isBondAlertHit()
        val alertTxt = if (bs.bondBuyAlertGp > 0L) "Alert: ${Formatters.formatGp(bs.bondBuyAlertGp)}" else "Set Alert"
        bBtns.addView(
            UiTheme.iconPillButton(
                context, p, R.drawable.ic_bell, alertTxt,
                if (alertHit) p.profit else p.textPrimary,
                if (alertHit) p.profitSoft else p.surfaceAlt,
                if (alertHit) p.profit else p.stroke,
                sizeSp = 11.5f
            ) {
                BonderDialogs.showGpInput(
                    context, p, "Target Bond Buy Price", "e.g. 9.8m (0 to clear)",
                    if (bs.bondBuyAlertGp > 0L) Formatters.formatGpExact(bs.bondBuyAlertGp).replace(" gp", "") else ""
                ) { gp ->
                    controller.updateBondState { it.copy(bondBuyAlertGp = gp) }
                }
            }
        )
        bCard.addView(bBtns)
        root.addView(bCard)
        root.addView(UiTheme.vSpace(context, 14f))

        // 2. Passive Bond Flips Header + Safe Toggle + Capital + Category + Search
        val fHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fHeader.addView(
            UiTheme.sectionHeader(context, p, R.drawable.ic_tab_market, "PASSIVE BOND FLIPS").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        fHeader.addView(
            UiTheme.filterPill(context, p, if (showOnlySafe) "Safe Only" else "All Items", showOnlySafe) {
                showOnlySafe = !showOnlySafe
                renderFlipsOnly()
            }
        )
        root.addView(fHeader)
        root.addView(UiTheme.vSpace(context, 8f))

        // Capital selector row
        val capRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val caps = listOf(1_000_000L to "1M", 5_000_000L to "5M", 10_000_000L to "10M", 25_000_000L to "25M")
        caps.forEachIndexed { idx, (valGp, lbl) ->
            if (idx > 0) capRow.addView(UiTheme.hSpace(context, 5f))
            capRow.addView(
                UiTheme.filterPill(context, p, lbl, bs.flipCapitalGp == valGp) {
                    controller.updateBondState { it.copy(flipCapitalGp = valGp) }
                }.apply {
                    setPadding(UiTheme.dp(context, 6f), UiTheme.dp(context, 6f), UiTheme.dp(context, 6f), UiTheme.dp(context, 6f))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
        }
        capRow.addView(UiTheme.hSpace(context, 5f))
        capRow.addView(
            UiTheme.filterPill(context, p, "Custom", caps.none { it.first == bs.flipCapitalGp }) {
                BonderDialogs.showGpInput(context, p, "Flip Capital Budget", "e.g. 15m", Formatters.formatGp(bs.flipCapitalGp)) { gp ->
                    controller.updateBondState { it.copy(flipCapitalGp = gp.coerceAtLeast(100_000L)) }
                }
            }.apply {
                setPadding(UiTheme.dp(context, 6f), UiTheme.dp(context, 6f), UiTheme.dp(context, 6f), UiTheme.dp(context, 6f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f)
            }
        )
        root.addView(capRow)
        root.addView(UiTheme.vSpace(context, 8f))

        // Search box
        val searchWrap = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiTheme.roundedBg(context, p.surface, 12f, p.stroke, 1f)
            setPadding(UiTheme.dp(context, 10f), UiTheme.dp(context, 2f), UiTheme.dp(context, 6f), UiTheme.dp(context, 2f))
        }
        searchWrap.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(p.textMuted)
                val sz = UiTheme.dp(context, 17f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 7f) }
            }
        )
        val searchEt = EditText(context).apply {
            hint = "Filter flip items (e.g. rune, herb, shark)..."
            setText(flipQuery)
            setHintTextColor(p.textMuted)
            setTextColor(p.textPrimary)
            textSize = 13f
            background = null
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val next = s?.toString() ?: ""
                    if (next != flipQuery) {
                        flipQuery = next
                        renderFlipsOnly()
                    }
                }
            })
        }
        searchWrap.addView(searchEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(searchWrap)
        root.addView(UiTheme.vSpace(context, 8f))

        // Category chips
        val catScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val catRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("All", "Runes", "Herbs", "Potions", "Food", "Supplies", "F2P").forEachIndexed { idx, cat ->
            if (idx > 0) catRow.addView(UiTheme.hSpace(context, 6f))
            catRow.addView(
                UiTheme.filterPill(context, p, cat, activeCategory == cat) {
                    activeCategory = cat
                    onRequestRebuild()
                }
            )
        }
        catScroll.addView(catRow)
        root.addView(catScroll)
        root.addView(UiTheme.vSpace(context, 10f))

        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        flipsContainer = container
        root.addView(container)
        renderFlipsOnly()

        return root
    }

    private fun renderFlipsOnly() {
        val p = currentPalette ?: return
        val container = flipsContainer ?: return
        container.removeAllViews()
        limitLabels.clear()

        val q = flipQuery.trim().lowercase(Locale.US)
        val shown = controller.flipOpportunities().filter { ev ->
            val okSafe = !showOnlySafe || ev.isSafe
            val okCat = activeCategory == "All" ||
                (activeCategory == "F2P" && !ev.def.members) ||
                ev.def.category.equals(activeCategory, ignoreCase = true)
            val okQuery = q.isEmpty() ||
                ev.def.name.lowercase(Locale.US).contains(q) ||
                ev.def.category.lowercase(Locale.US).contains(q)
            okSafe && okCat && okQuery
        }

        if (shown.isEmpty()) {
            val empty = UiTheme.card(context, p, radiusDp = 14f, padDp = 14f)
            empty.addView(
                UiTheme.label(
                    context,
                    "No flips match your filters under current live prices. Try toggling 'Safe Only' off or refreshing GE data.",
                    13f,
                    p.textSecondary
                )
            )
            container.addView(empty)
            return
        }

        for (ev in shown.take(25)) {
            container.addView(flipCard(ev, p))
            container.addView(UiTheme.vSpace(context, 8f))
        }
    }

    fun tickLimits() {
        val now = System.currentTimeMillis()
        val limits = controller.bondState.limitResetsMs
        for ((itemId, tv) in limitLabels) {
            val rem = ((limits[itemId] ?: 0L) - now).coerceAtLeast(0L)
            tv.text = if (rem <= 0L) "Limit Ready" else "4h Limit: ${Formatters.formatCountdownMillis(rem).replace(" left", "")}"
        }
    }

    private fun flipCard(ev: FlipCandidateEval, p: Palette): View {
        val card = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f)
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val l = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        l.addView(UiTheme.label(context, ev.def.name, 14f, p.textPrimary, bold = true, maxLines = 1))
        l.addView(
            UiTheme.label(
                context,
                "${ev.def.category} · ${if (ev.def.members) "P2P" else "F2P"} · Safety ${ev.safetyScore}/100 · Vol ${Formatters.formatGp(ev.vol24h)}",
                11f,
                p.textMuted,
                tabular = true,
                maxLines = 1
            )
        )
        top.addView(l)
        val vFg = if (ev.isSafe) p.profit else if (ev.netProfitPerUnit > 0L) p.warning else p.loss
        val vBg = if (ev.isSafe) p.profitSoft else if (ev.netProfitPerUnit > 0L) p.warningSoft else p.lossSoft
        top.addView(UiTheme.chip(context, ev.verdict, vBg, vFg, sizeSp = 10.5f))
        card.addView(top)
        card.addView(UiTheme.vSpace(context, 7f))

        val mid = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        mid.addView(metricCell("Buy", Formatters.formatGpExact(ev.buyPrice).replace(" gp", ""), p.textPrimary, p))
        mid.addView(metricCell("Sell", Formatters.formatGpExact(ev.sellPrice).replace(" gp", ""), p.textPrimary, p))
        mid.addView(metricCell("Qty", "${ev.suggestedQty}", p.textSecondary, p))
        mid.addView(metricCell("Est. Profit", Formatters.formatGp(ev.profitPerLimit, showPlus = ev.profitPerLimit > 0L), if (ev.profitPerLimit >= 0L) p.profit else p.loss, p))
        card.addView(mid)

        if (ev.reasons.isNotEmpty()) {
            card.addView(UiTheme.vSpace(context, 5f))
            val roiStr = String.format(Locale.US, "ROI %.1f%% · Tax %d/ea", ev.roiPct, ev.taxPerUnit)
            card.addView(UiTheme.label(context, "$roiStr · ${ev.reasons.joinToString(" · ")}", 11f, p.textMuted, tabular = true))
        }

        val now = System.currentTimeMillis()
        val limitEnd = controller.bondState.limitResetsMs[ev.def.id] ?: 0L
        val limitRem = (limitEnd - now).coerceAtLeast(0L)

        card.addView(UiTheme.vSpace(context, 8f))
        val btns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btns.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_plus, "Log Flip", p.accentText, p.accent, sizeSp = 11.5f) {
                val init = if (ev.profitPerLimit > 0L) Formatters.formatGpExact(ev.profitPerLimit).replace(" gp", "") else ""
                BonderDialogs.showGpInput(context, p, "Log Flip Profit (${ev.def.name})", "e.g. 85k", init) { gp ->
                    controller.logManualProfit("Flip: ${ev.def.name}", gp, 0.5, isPassive = true)
                }
            }
        )
        btns.addView(UiTheme.hSpace(context, 8f))
        if (limitRem > 0L) {
            val tv = UiTheme.chip(
                context,
                "4h Limit: ${Formatters.formatCountdownMillis(limitRem).replace(" left", "")}",
                p.f2pSoft, p.f2p, sizeSp = 11f
            )
            limitLabels.add(ev.def.id to tv)
            btns.addView(tv)
            btns.addView(UiTheme.hSpace(context, 7f))
            btns.addView(
                UiTheme.label(context, "Clear", 11.5f, p.textMuted, bold = true).apply {
                    setOnClickListener { controller.clearFlipLimit(ev.def.id) }
                }
            )
        } else {
            btns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_timer, "Start 4h Limit", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                    controller.markFlipLimitHit(ev.def.id, ev.def.name)
                }
            )
        }
        card.addView(btns)
        return card
    }

    private fun metricCell(label: String, value: String, color: Int, p: Palette): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiTheme.label(context, label, 10.5f, p.textMuted))
            addView(UiTheme.label(context, value, 12.5f, color, bold = true, tabular = true, maxLines = 1))
        }
    }
}

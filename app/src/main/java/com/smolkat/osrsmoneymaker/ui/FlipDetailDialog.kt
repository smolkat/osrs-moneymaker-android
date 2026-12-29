package com.smolkat.osrsmoneymaker.ui

import android.app.AlertDialog
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.smolkat.osrsmoneymaker.R
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.data.AppController
import com.smolkat.osrsmoneymaker.flipper.AnalyzedItem
import com.smolkat.osrsmoneymaker.flipper.CostBreakdownBar
import com.smolkat.osrsmoneymaker.flipper.GeMath
import com.smolkat.osrsmoneymaker.flipper.MarketRegime
import com.smolkat.osrsmoneymaker.flipper.PriceHistoryChart
import com.smolkat.osrsmoneymaker.flipper.RiskFlag
import com.smolkat.osrsmoneymaker.flipper.TradeVerdict
import com.smolkat.osrsmoneymaker.flipper.VolumeFlowBar
import java.util.Locale

object FlipDetailDialog {
    fun show(
        context: Context,
        controller: AppController,
        p: Palette,
        itemId: Int,
        onActionDone: () -> Unit
    ) {
        val engine = controller.flipEngine
        engine.ensureHistoryForItem(itemId)

        var selectedWindowDays = 7
        var dialogRef: AlertDialog? = null

        val dlgTheme = if (p.isLight) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert

        val outerScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 16f)
            setPadding(pad, UiTheme.dp(context, 14f), pad, UiTheme.dp(context, 12f))
        }
        outerScroll.addView(body)

        val currentAnalyzed = engine.getAnalyzedById(itemId) ?: return
        var buyVal = currentAnalyzed.suggestedBuy.coerceAtLeast(currentAnalyzed.item.low.coerceAtLeast(1L))
        var sellVal = currentAnalyzed.suggestedSell.coerceAtLeast(currentAnalyzed.item.high.coerceAtLeast(buyVal))
        val defaultQty = if (buyVal > 0L) {
            (engine.settings.slotBudgetGp / buyVal).toInt().coerceIn(1, currentAnalyzed.item.limit.coerceAtLeast(1))
        } else 1
        var qtyVal = defaultQty

        lateinit var renderContent: () -> Unit
        var updateSim: (() -> Unit)? = null

        val histListener: () -> Unit = {
            if (dialogRef?.isShowing == true) {
                renderContent()
            }
        }

        renderContent = renderBlock@{
            val a = engine.getAnalyzedById(itemId) ?: return@renderBlock
            val item = a.item
            val ta = a.technical
            val hist = engine.getHistoryForItem(itemId)
            val loadingHist = engine.isHistoryLoading(itemId)

            body.removeAllViews()

            // Header row with title, category, star, close
            val hdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            titleCol.addView(UiTheme.label(context, item.name, 18f, p.textPrimary, bold = true, maxLines = 2))
            titleCol.addView(
                UiTheme.label(
                    context,
                    "${item.category.label} · Limit ${GeMath.formatGp(item.limit.toLong())}/4h · ${if (item.taxExempt) "0% Tax" else "2% Tax"}",
                    11.5f,
                    p.textMuted,
                    tabular = true
                )
            )
            hdr.addView(titleCol)
            hdr.addView(
                ImageView(context).apply {
                    setImageResource(if (a.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
                    setColorFilter(if (a.isFavorite) p.accent else p.textMuted)
                    val sz = UiTheme.dp(context, 34f)
                    val pd = UiTheme.dp(context, 6f)
                    setPadding(pd, pd, pd, pd)
                    layoutParams = LinearLayout.LayoutParams(sz, sz)
                    setOnClickListener {
                        engine.toggleFavorite(item.id)
                        renderContent()
                        onActionDone()
                    }
                }
            )
            body.addView(hdr)
            body.addView(UiTheme.vSpace(context, 8f))

            // Verdict + Score chips
            val chipScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val (vFg, vBg) = verdictColors(ta.verdict, p)
            chipRow.addView(UiTheme.chip(context, "Score ${a.flipScore}/100", p.accentSoft, p.accent, sizeSp = 10.5f))
            chipRow.addView(UiTheme.hSpace(context, 6f))
            chipRow.addView(UiTheme.chip(context, ta.verdict.label, vBg, vFg, sizeSp = 10.5f))
            chipRow.addView(UiTheme.hSpace(context, 6f))
            chipRow.addView(UiTheme.chip(context, ta.regime.label, p.surfaceAlt, p.textSecondary, sizeSp = 10.5f))
            if (a.limitReached) {
                chipRow.addView(UiTheme.hSpace(context, 6f))
                chipRow.addView(UiTheme.chip(context, "Limit ${GeMath.formatCountdownMs(a.limitRemainingMs)}", p.lossSoft, p.loss, sizeSp = 10.5f))
            }
            for (flag in a.riskFlags.take(5)) {
                chipRow.addView(UiTheme.hSpace(context, 5f))
                val isWarn = flag in setOf(RiskFlag.SPIKE_HIGH, RiskFlag.FALLING, RiskFlag.ABNORMAL_SPREAD, RiskFlag.LOW_VOL)
                chipRow.addView(
                    UiTheme.chip(
                        context,
                        flag.label,
                        if (isWarn) p.lossSoft else p.surfaceAlt,
                        if (isWarn) p.loss else p.textMuted,
                        sizeSp = 10f
                    )
                )
            }
            chipScroll.addView(chipRow)
            body.addView(chipScroll)
            body.addView(UiTheme.vSpace(context, 10f))

            // Live Stats Row
            val statsCard = UiTheme.card(context, p, radiusDp = 12f, padDp = 10f, fill = p.surfaceAlt)
            val sRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            sRow.addView(miniStat(context, p, "Insta-Sell", GeMath.formatCompact(item.low), p.f2p))
            sRow.addView(miniStat(context, p, "Insta-Buy", GeMath.formatCompact(item.high), p.warning))
            sRow.addView(miniStat(context, p, "Net Margin", GeMath.formatSignedGp(a.netMargin), if (a.netMargin >= 0L) p.profit else p.loss))
            sRow.addView(miniStat(context, p, "ROI", String.format(Locale.US, "%.1f%%", a.roiPct), if (a.roiPct >= 0) p.profit else p.loss))
            statsCard.addView(sRow)
            statsCard.addView(UiTheme.vSpace(context, 7f))
            val sRow2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            sRow2.addView(miniStat(context, p, "Max 4h", GeMath.formatCompact(a.maxProfit), if (a.maxProfit >= 0L) p.profit else p.loss))
            sRow2.addView(miniStat(context, p, "Est. GP/hr", GeMath.formatCompact(a.gpPerHour.toLong()), p.accent))
            sRow2.addView(miniStat(context, p, "Round Trip", GeMath.formatDurationHours(a.roundTripHours), p.textPrimary))
            sRow2.addView(miniStat(context, p, "24h Vol", GeMath.formatCompact(a.totalVol24h), p.textSecondary))
            statsCard.addView(sRow2)
            body.addView(statsCard)
            body.addView(UiTheme.vSpace(context, 10f))

            // Volume flow bar
            val flowRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            flowRow.addView(
                UiTheme.label(context, "Buy Flow ${GeMath.formatCompact(item.vol24hLow)}", 10.5f, p.f2p, tabular = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            flowRow.addView(UiTheme.label(context, "Sell Flow ${GeMath.formatCompact(item.vol24hHigh)}", 10.5f, p.warning, tabular = true))
            body.addView(flowRow)
            body.addView(UiTheme.vSpace(context, 3f))
            body.addView(
                VolumeFlowBar(context).apply {
                    setData(item.vol24hLow, item.vol24hHigh, p.f2p, p.warning, p.surfaceAlt)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 7f))
                }
            )
            body.addView(UiTheme.vSpace(context, 12f))

            // Multi-timeframe Chart (7d / 30d / 90d)
            val chartHdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            chartHdr.addView(
                UiTheme.label(
                    context,
                    if (loadingHist) "Price History (loading…)" else "Price History",
                    12.5f,
                    p.textPrimary,
                    bold = true
                ).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            )
            listOf(7 to "7d", 30 to "30d", 90 to "90d").forEachIndexed { idx, (days, lbl) ->
                if (idx > 0) chartHdr.addView(UiTheme.hSpace(context, 5f))
                chartHdr.addView(
                    UiTheme.filterPill(context, p, lbl, selectedWindowDays == days) {
                        selectedWindowDays = days
                        renderContent()
                    }.apply {
                        setPadding(UiTheme.dp(context, 8f), UiTheme.dp(context, 4f), UiTheme.dp(context, 8f), UiTheme.dp(context, 4f))
                    }
                )
            }
            body.addView(chartHdr)
            body.addView(UiTheme.vSpace(context, 6f))

            val pts = when {
                hist == null -> emptyList()
                selectedWindowDays == 7 -> hist.hourly.ifEmpty { hist.sixHourly.takeLast(28) }
                selectedWindowDays == 30 -> hist.sixHourly.takeLast(120)
                else -> hist.sixHourly.takeLast(360)
            }
            val medLine = if (selectedWindowDays == 7) ta.median7d else ta.median30d
            val liveMid = if (item.low > 0L && item.high > 0L) (item.low + item.high) / 2L else maxOf(item.low, item.high)
            val chartCard = UiTheme.card(context, p, radiusDp = 12f, padDp = 6f, fill = p.surfaceAlt)
            chartCard.addView(
                PriceHistoryChart(context).apply {
                    setData(
                        pts = pts,
                        liveMid = liveMid,
                        median = medLine,
                        lineCol = p.accent,
                        maCol = p.f2p,
                        spikeCol = p.loss,
                        volCol = UiTheme.withAlpha(p.textMuted, 0x66),
                        textCol = p.textMuted,
                        gridCol = UiTheme.withAlpha(p.stroke, 0xBB),
                        liveCol = p.profit
                    )
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 155f))
                }
            )
            body.addView(chartCard)
            body.addView(UiTheme.vSpace(context, 10f))

            // Technical Analysis card
            val taCard = UiTheme.card(context, p, radiusDp = 12f, padDp = 10f, fill = p.surfaceAlt)
            taCard.addView(UiTheme.label(context, "TECHNICAL ANALYSIS · RISK ${ta.riskScore}/100", 10.5f, p.accent, bold = true))
            taCard.addView(UiTheme.vSpace(context, 6f))
            val tRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            tRow.addView(miniStat(context, p, "MAD Z-7d", String.format(Locale.US, "%+.1f", ta.madZ7d), if (kotlin.math.abs(ta.madZ7d) >= 2.2) p.loss else p.textPrimary))
            tRow.addView(miniStat(context, p, "RSI-14", ta.rsi14_7d?.let { String.format(Locale.US, "%.0f", it) } ?: "—", if ((ta.rsi14_7d ?: 50.0) >= 70) p.warning else p.textPrimary))
            tRow.addView(miniStat(context, p, "BB %B", ta.bbPercentB?.let { String.format(Locale.US, "%.0f%%", it * 100.0) } ?: "—", p.textPrimary))
            tRow.addView(miniStat(context, p, "Trend 7d", String.format(Locale.US, "%+.1f%%/d", ta.slope7dPctPerDay), if (ta.slope7dPctPerDay < -1.0) p.loss else p.profit))
            taCard.addView(tRow)
            if (ta.reasons.isNotEmpty()) {
                taCard.addView(UiTheme.vSpace(context, 6f))
                for (r in ta.reasons.take(4)) {
                    taCard.addView(UiTheme.label(context, "• $r", 11.5f, p.textSecondary))
                }
            }
            body.addView(taCard)
            body.addView(UiTheme.vSpace(context, 12f))

            // Profit Simulator & Scenarios
            body.addView(UiTheme.label(context, "FLIP SIMULATOR", 11f, p.accent, bold = true))
            body.addView(UiTheme.vSpace(context, 6f))

            val simCard = UiTheme.card(context, p, radiusDp = 12f, padDp = 10f, fill = p.surfaceAlt)
            val inputsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

            fun makeSimInput(label: String, initial: String, onParsed: (Long) -> Unit): LinearLayout {
                return LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(UiTheme.label(context, label, 10f, p.textMuted))
                    val et = EditText(context).apply {
                        setText(initial)
                        setTextColor(p.textPrimary)
                        setHintTextColor(p.textMuted)
                        textSize = 13f
                        inputType = InputType.TYPE_CLASS_TEXT
                        isSingleLine = true
                        background = UiTheme.roundedBg(context, p.surface, 8f, p.stroke, 1f)
                        setPadding(UiTheme.dp(context, 8f), UiTheme.dp(context, 6f), UiTheme.dp(context, 8f), UiTheme.dp(context, 6f))
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) = Unit
                            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
                            override fun afterTextChanged(s: Editable?) {
                                val parsed = GeMath.parseGpInput(s?.toString() ?: "")
                                if (parsed != null && parsed > 0L) {
                                    onParsed(parsed)
                                    updateSim?.invoke()
                                }
                            }
                        })
                    }
                    addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = UiTheme.dp(context, 2f)
                    })
                }
            }

            inputsRow.addView(makeSimInput("Buy (gp)", buyVal.toString()) { buyVal = it })
            inputsRow.addView(UiTheme.hSpace(context, 6f))
            inputsRow.addView(makeSimInput("Sell (gp)", sellVal.toString()) { sellVal = it })
            inputsRow.addView(UiTheme.hSpace(context, 6f))
            inputsRow.addView(makeSimInput("Qty", qtyVal.toString()) { qtyVal = it.toInt().coerceIn(1, 2_000_000) })
            simCard.addView(inputsRow)
            simCard.addView(UiTheme.vSpace(context, 8f))

            val simSummaryTv = UiTheme.label(context, "", 12.5f, p.textPrimary, bold = true, tabular = true)
            val simBreakdown = CostBreakdownBar(context).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 8f))
            }
            val scenariosBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

            simCard.addView(simSummaryTv)
            simCard.addView(UiTheme.vSpace(context, 5f))
            simCard.addView(simBreakdown)
            simCard.addView(UiTheme.vSpace(context, 7f))
            simCard.addView(scenariosBox)
            body.addView(simCard)

            updateSim = {
                val taxUnit = GeMath.calcGeTax(sellVal, item.taxExempt)
                val netUnit = (sellVal - taxUnit) - buyVal
                val totalBuy = buyVal * qtyVal.toLong()
                val totalTax = taxUnit * qtyVal.toLong()
                val totalNet = netUnit * qtyVal.toLong()
                val be = GeMath.calcBreakEvenSell(buyVal, item.taxExempt)
                val roi = if (buyVal > 0L) (netUnit.toDouble() / buyVal.toDouble()) * 100.0 else 0.0
                simSummaryTv.text = "Net ${GeMath.formatSignedGp(totalNet)} gp (${String.format(Locale.US, "%.1f%%", roi)}) · Tax ${GeMath.formatCompact(totalTax)} · BE ${GeMath.formatGp(be)}"
                simSummaryTv.setTextColor(if (totalNet >= 0L) p.profit else p.loss)
                simBreakdown.setData(totalBuy, totalTax, totalNet, p.f2p, p.loss, if (totalNet >= 0L) p.profit else p.warning, p.surface)

                scenariosBox.removeAllViews()
                val scenarios = GeMath.buildScenarios(item, buyVal, sellVal, qtyVal, engine.latestRefTimeSec)
                scenarios.forEachIndexed { idx, sc ->
                    if (idx > 0) scenariosBox.addView(UiTheme.vSpace(context, 4f))
                    val sr = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    sr.addView(
                        UiTheme.label(context, sc.label, 11f, p.textSecondary, bold = idx == 1).apply {
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
                        }
                    )
                    sr.addView(
                        UiTheme.label(
                            context,
                            "${GeMath.formatCompact(sc.buyPrice)}→${GeMath.formatCompact(sc.sellPrice)}",
                            11f, p.textMuted, tabular = true
                        ).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f) }
                    )
                    sr.addView(
                        UiTheme.label(
                            context,
                            "${GeMath.formatSignedGp(sc.netProfit)} (${GeMath.formatDurationHours(sc.buyEst.hours + sc.sellEst.hours)})",
                            11f, if (sc.netProfit >= 0L) p.profit else p.loss, bold = true, tabular = true
                        )
                    )
                    scenariosBox.addView(sr)
                }
            }
            updateSim?.invoke()

            body.addView(UiTheme.vSpace(context, 12f))

            // Primary Actions
            val actRow1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            actRow1.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_plus, "Add GE Slot", p.accentText, p.accent, sizeSp = 12f) {
                    val ok = engine.addSlot(item.id, item.name, qtyVal, buyVal, sellVal, item.taxExempt)
                    if (ok) {
                        dialogRef?.dismiss()
                        onActionDone()
                    }
                }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            )
            actRow1.addView(UiTheme.hSpace(context, 8f))
            actRow1.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_coin, "Log to Vault", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 12f) {
                    val taxUnit = GeMath.calcGeTax(sellVal, item.taxExempt)
                    val netTotal = ((sellVal - taxUnit) - buyVal) * qtyVal.toLong()
                    val init = if (netTotal > 0L) Formatters.formatGpExact(netTotal).replace(" gp", "") else ""
                    BonderDialogs.showGpInput(context, p, "Log Flip Profit (${item.name})", "e.g. 120k", init) { gp ->
                        controller.logManualProfit("Flip: ${item.name}", gp, 0.5, isPassive = true)
                        dialogRef?.dismiss()
                        onActionDone()
                    }
                }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            )
            body.addView(actRow1)
            body.addView(UiTheme.vSpace(context, 8f))

            val actRow2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            if (a.limitReached) {
                actRow2.addView(
                    UiTheme.iconPillButton(context, p, R.drawable.ic_refresh, "Clear 4h Limit", p.warning, p.warningSoft, p.warning, sizeSp = 11.5f) {
                        engine.clearLimit(item.id)
                        renderContent()
                        onActionDone()
                    }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                )
            } else {
                actRow2.addView(
                    UiTheme.iconPillButton(context, p, R.drawable.ic_timer, "Start 4h Limit", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                        engine.markLimitHit(item.id, item.name)
                        renderContent()
                        onActionDone()
                    }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                )
            }
            actRow2.addView(UiTheme.hSpace(context, 8f))
            actRow2.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_refresh, "Refresh TA", p.f2p, p.f2pSoft, sizeSp = 11.5f) {
                    engine.ensureHistoryForItem(item.id, force = true)
                }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            )
            if (item.isCustom) {
                actRow2.addView(UiTheme.hSpace(context, 8f))
                actRow2.addView(
                    UiTheme.iconButton(context, p, R.drawable.ic_trash, p.loss) {
                        engine.removeCustomItem(item.id)
                        dialogRef?.dismiss()
                        onActionDone()
                    }
                )
            }
            body.addView(actRow2)
        }

        renderContent()

        dialogRef = AlertDialog.Builder(context, dlgTheme)
            .setView(outerScroll)
            .setNegativeButton("Close", null)
            .create()
        dialogRef?.setOnDismissListener { engine.removeListener(histListener) }
        engine.addListener(histListener)
        dialogRef?.show()
    }

    fun verdictColors(verdict: TradeVerdict, p: Palette): Pair<Int, Int> = when (verdict) {
        TradeVerdict.STRONG_FLIP, TradeVerdict.GOOD_FLIP -> p.profit to p.profitSoft
        TradeVerdict.CAUTION -> p.warning to p.warningSoft
        TradeVerdict.AVOID_SPIKE, TradeVerdict.AVOID_FALLING -> p.loss to p.lossSoft
        TradeVerdict.WAIT_DATA -> p.f2p to p.f2pSoft
    }

    private fun miniStat(context: Context, p: Palette, label: String, value: String, color: Int): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiTheme.label(context, label, 10f, p.textMuted))
            addView(UiTheme.label(context, value, 12.5f, color, bold = true, tabular = true, maxLines = 1))
        }
    }

    fun showAddWikiItemDialog(context: Context, controller: AppController, p: Palette, onAdded: () -> Unit) {
        val engine = controller.flipEngine
        val dlgTheme = if (p.isLight) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert

        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 16f)
            setPadding(pad, UiTheme.dp(context, 12f), pad, UiTheme.dp(context, 8f))
        }
        val statusTv = UiTheme.label(context, "Loading Wiki item database…", 11.5f, p.textMuted)
        val searchEt = EditText(context).apply {
            hint = "Search any tradeable OSRS item…"
            setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted)
            textSize = 13.5f
            isSingleLine = true
            background = UiTheme.roundedBg(context, p.surfaceAlt, 10f, p.stroke, 1f)
            setPadding(UiTheme.dp(context, 10f), UiTheme.dp(context, 8f), UiTheme.dp(context, 10f), UiTheme.dp(context, 8f))
        }
        val resultsBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            addView(resultsBox)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 280f)).apply {
                topMargin = UiTheme.dp(context, 8f)
            }
        }
        wrap.addView(statusTv)
        wrap.addView(UiTheme.vSpace(context, 6f))
        wrap.addView(searchEt)
        wrap.addView(scroll)

        val dlg = AlertDialog.Builder(context, dlgTheme)
            .setTitle("Add Any GE Item")
            .setView(wrap)
            .setNegativeButton("Close", null)
            .create()

        var allMapping = engine.mappingCache
        fun renderMatches(query: String) {
            resultsBox.removeAllViews()
            val q = query.trim().lowercase(Locale.US)
            val matches = if (q.isEmpty()) allMapping.take(25)
            else allMapping.filter { it.name.lowercase(Locale.US).contains(q) }.take(35)
            if (matches.isEmpty()) {
                resultsBox.addView(UiTheme.label(context, "No matching items.", 12f, p.textMuted))
                return
            }
            matches.forEachIndexed { idx, m ->
                if (idx > 0) resultsBox.addView(UiTheme.divider(context, p, 4f))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, UiTheme.dp(context, 6f), 0, UiTheme.dp(context, 6f))
                    setOnClickListener {
                        engine.addCustomItem(m)
                        dlg.dismiss()
                        onAdded()
                    }
                }
                val l = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                l.addView(UiTheme.label(context, m.name, 13f, p.textPrimary, bold = true))
                l.addView(UiTheme.label(context, "Limit ${GeMath.formatGp(m.limit.toLong())}/4h · ${if (m.members) "P2P" else "F2P"}", 11f, p.textMuted))
                row.addView(l)
                row.addView(UiTheme.chip(context, "+ Add", p.accentSoft, p.accent, sizeSp = 10.5f))
                resultsBox.addView(row)
            }
        }

        searchEt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) = Unit
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                renderMatches(s?.toString() ?: "")
            }
        })

        dlg.show()
        engine.loadWikiMapping { loaded, err ->
            if (!dlg.isShowing) return@loadWikiMapping
            if (err != null) {
                statusTv.text = "Error: $err"
                statusTv.setTextColor(p.loss)
            } else {
                allMapping = loaded
                statusTv.text = "${loaded.size} tradeable OSRS items ready — tap to add"
                statusTv.setTextColor(p.profit)
                renderMatches(searchEt.text?.toString() ?: "")
            }
        }
    }
}

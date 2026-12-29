package com.smolkat.osrsmoneymaker.ui

import android.app.AlertDialog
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
import com.smolkat.osrsmoneymaker.data.AppController
import com.smolkat.osrsmoneymaker.flipper.AnalyzedItem
import com.smolkat.osrsmoneymaker.flipper.CapitalAllocBar
import com.smolkat.osrsmoneymaker.flipper.FlipSyncStatus
import com.smolkat.osrsmoneymaker.flipper.GeMath
import com.smolkat.osrsmoneymaker.flipper.GeSlot
import com.smolkat.osrsmoneymaker.flipper.ItemCategory
import com.smolkat.osrsmoneymaker.flipper.ProfitBarChart
import com.smolkat.osrsmoneymaker.flipper.SlotMarketDelta
import com.smolkat.osrsmoneymaker.flipper.SlotStatus
import com.smolkat.osrsmoneymaker.flipper.SortOption
import java.util.Locale

class MarketTabView(
    private val context: Context,
    private val controller: AppController,
    private val onRequestRebuild: () -> Unit
) {
    private enum class SubTab(val label: String) {
        FLIPS("Flips"),
        SLOTS("GE Slots"),
        BOND("Bond")
    }

    private var activeSubTab: SubTab = SubTab.FLIPS
    private var showOnlySafeBondFlips: Boolean = true
    private var activeBondCategory: String = "All"
    private var bondFlipQuery: String = ""
    private var scannerQuery: String = controller.flipEngine.filter.searchQuery
    private val limitLabels = ArrayList<Pair<Int, TextView>>()
    private var flipsListContainer: LinearLayout? = null
    private var bondFlipsContainer: LinearLayout? = null
    private var currentPalette: Palette? = null

    fun build(p: Palette): View {
        limitLabels.clear()
        currentPalette = p
        val engine = controller.flipEngine
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 14f)
            setPadding(pad, UiTheme.dp(context, 14f), pad, UiTheme.dp(context, 24f))
        }

        // Header
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hdrLeft.addView(UiTheme.label(context, "GE Market", 22f, p.textPrimary, bold = true))
        val syncTxt = when (activeSubTab) {
            SubTab.BOND -> "Live Old School Bond timing & passive flips"
            else -> {
                val taPart = if (engine.taScanStatus.isNotEmpty()) " · ${engine.taScanStatus}" else ""
                "${engine.lastSyncMessage}$taPart"
            }
        }
        val syncCol = when {
            activeSubTab == SubTab.BOND -> p.textSecondary
            engine.syncStatus == FlipSyncStatus.LIVE -> p.profit
            engine.syncStatus == FlipSyncStatus.OFFLINE -> p.warning
            else -> p.textSecondary
        }
        hdrLeft.addView(UiTheme.label(context, syncTxt, 11.5f, syncCol, tabular = true, maxLines = 1))
        hdr.addView(hdrLeft)
        hdr.addView(
            UiTheme.iconButton(context, p, R.drawable.ic_refresh, p.accent) {
                if (activeSubTab == SubTab.BOND) {
                    controller.refreshLivePrices()
                } else {
                    engine.syncMarket()
                }
            }
        )
        root.addView(hdr)
        root.addView(UiTheme.vSpace(context, 10f))

        // 3-Mode Sub-tab Switcher
        val subRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = UiTheme.roundedBg(context, p.surfaceAlt, 12f, p.stroke, 1f)
            val pad = UiTheme.dp(context, 3f)
            setPadding(pad, pad, pad, pad)
        }
        val slotCount = engine.slots.size
        val itemsCount = engine.items.size
        SubTab.entries.forEach { st ->
            val sel = st == activeSubTab
            val lbl = when (st) {
                SubTab.FLIPS -> "Flips ($itemsCount)"
                SubTab.SLOTS -> "Slots ($slotCount/${engine.settings.maxSlots})"
                SubTab.BOND -> "Bond"
            }
            val tv = UiTheme.label(
                context, lbl, 12f,
                if (sel) p.accentText else p.textSecondary,
                bold = true, maxLines = 1
            ).apply {
                gravity = Gravity.CENTER
                background = if (sel) UiTheme.roundedBg(context, p.accent, 9f) else null
                setPadding(UiTheme.dp(context, 6f), UiTheme.dp(context, 7f), UiTheme.dp(context, 6f), UiTheme.dp(context, 7f))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    if (activeSubTab != st) {
                        activeSubTab = st
                        onRequestRebuild()
                    }
                }
            }
            subRow.addView(tv)
        }
        root.addView(subRow)
        root.addView(UiTheme.vSpace(context, 12f))

        when (activeSubTab) {
            SubTab.FLIPS -> buildFlipsScanner(root, p)
            SubTab.SLOTS -> buildSlotsView(root, p)
            SubTab.BOND -> buildBondView(root, p)
        }

        return root
    }

    // -------------------------------------------------------------------------
    // SUB-TAB 1: 500+ GE Flipper Scanner (Technical Analysis + Spike Guards)
    // -------------------------------------------------------------------------
    private fun buildFlipsScanner(root: LinearLayout, p: Palette) {
        val engine = controller.flipEngine
        val s = engine.settings
        val f = engine.filter

        // Capital & Budget Summary Bar
        val capCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 11f)
        val capRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        capRow.addView(metricCell("Capital", GeMath.formatCompact(s.capitalGp), p.textPrimary, p))
        capRow.addView(metricCell("Reserve", GeMath.formatCompact(s.reserveGp), p.f2p, p))
        capRow.addView(metricCell("Per Slot", GeMath.formatCompact(s.slotBudgetGp), p.accent, p))
        capRow.addView(
            UiTheme.filterPill(context, p, "Edit", false) {
                BonderDialogs.showGpInput(
                    context, p, "Flipping Capital Stack", "e.g. 15m or 50m",
                    Formatters.formatGpExact(s.capitalGp).replace(" gp", "")
                ) { gp ->
                    val nextCap = gp.coerceAtLeast(100_000L)
                    val nextRes = s.reserveGp.coerceAtMost(nextCap / 2L)
                    engine.updateSettings { it.copy(capitalGp = nextCap, reserveGp = nextRes) }
                    controller.updateBondState { it.copy(flipCapitalGp = nextCap) }
                }
            }.apply {
                setPadding(UiTheme.dp(context, 10f), UiTheme.dp(context, 6f), UiTheme.dp(context, 10f), UiTheme.dp(context, 6f))
            }
        )
        capCard.addView(capRow)
        root.addView(capCard)
        root.addView(UiTheme.vSpace(context, 9f))

        // Top Opportunity Highlight Card
        val topPick = engine.getTopOpportunity()
        if (topPick != null && topPick.netMargin > 0L) {
            val (vFg, vBg) = FlipDetailDialog.verdictColors(topPick.technical.verdict, p)
            val hero = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f, fill = p.accentSoft, borderColor = p.accent)
            hero.setOnClickListener { FlipDetailDialog.show(context, controller, p, topPick.item.id) { onRequestRebuild() } }
            val hTop = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val hl = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            hl.addView(UiTheme.label(context, "TOP SAFE PICK · SCORE ${topPick.flipScore}", 10f, p.accent, bold = true))
            hl.addView(UiTheme.label(context, topPick.item.name, 15.5f, p.textPrimary, bold = true, maxLines = 1))
            hl.addView(
                UiTheme.label(
                    context,
                    "Buy ${GeMath.formatCompact(topPick.suggestedBuy)} → Sell ${GeMath.formatCompact(topPick.suggestedSell)} · Max ${GeMath.formatCompact(topPick.maxProfit)}",
                    11.5f, p.textSecondary, tabular = true
                )
            )
            hTop.addView(hl)
            hTop.addView(UiTheme.chip(context, topPick.technical.verdict.label, vBg, vFg, sizeSp = 10f))
            hero.addView(hTop)
            root.addView(hero)
            root.addView(UiTheme.vSpace(context, 9f))
        }

        // Search + Add Any Wiki Item
        val sRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val searchWrap = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiTheme.roundedBg(context, p.surface, 12f, p.stroke, 1f)
            setPadding(UiTheme.dp(context, 10f), UiTheme.dp(context, 2f), UiTheme.dp(context, 6f), UiTheme.dp(context, 2f))
            layoutParams = LinearLayout.LayoutParams(0, UiTheme.dp(context, 40f), 1f)
        }
        searchWrap.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(p.textMuted)
                val sz = UiTheme.dp(context, 16f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 7f) }
            }
        )
        val searchEt = EditText(context).apply {
            hint = "Search ${engine.items.size} GE items…"
            setText(scannerQuery)
            setHintTextColor(p.textMuted)
            setTextColor(p.textPrimary)
            textSize = 13f
            background = null
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) = Unit
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != scannerQuery) {
                        scannerQuery = q
                        engine.updateFilter { it.copy(searchQuery = q) }
                        renderScannerListOnly()
                    }
                }
            })
        }
        searchWrap.addView(searchEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sRow.addView(searchWrap)
        sRow.addView(UiTheme.hSpace(context, 7f))
        sRow.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_plus, "Add", p.accentText, p.accent, sizeSp = 12f) {
                FlipDetailDialog.showAddWikiItemDialog(context, controller, p) { onRequestRebuild() }
            }
        )
        root.addView(sRow)
        root.addView(UiTheme.vSpace(context, 8f))

        // Category Chips
        val catScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val catRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        ItemCategory.entries.forEachIndexed { idx, cat ->
            if (idx > 0) catRow.addView(UiTheme.hSpace(context, 6f))
            catRow.addView(
                UiTheme.filterPill(context, p, cat.label, f.category == cat) {
                    engine.updateFilter { it.copy(category = cat) }
                    onRequestRebuild()
                }
            )
        }
        catScroll.addView(catRow)
        root.addView(catScroll)
        root.addView(UiTheme.vSpace(context, 6f))

        // Quick Guard Toggles + Sort
        val togScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val togRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun addToggle(lbl: String, active: Boolean, onClick: () -> Unit) {
            if (togRow.childCount > 0) togRow.addView(UiTheme.hSpace(context, 5f))
            togRow.addView(
                UiTheme.filterPill(context, p, lbl, active) {
                    onClick()
                    onRequestRebuild()
                }
            )
        }
        addToggle("Safe TA", f.safeTaOnly) { engine.updateFilter { it.copy(safeTaOnly = !it.safeTaOnly) } }
        addToggle("Fits Slot", f.fitsSlotOnly) { engine.updateFilter { it.copy(fitsSlotOnly = !it.fitsSlotOnly) } }
        addToggle("Fits Stack", f.fitsStackOnly) { engine.updateFilter { it.copy(fitsStackOnly = !it.fitsStackOnly) } }
        addToggle("Fast", f.fastOnly) { engine.updateFilter { it.copy(fastOnly = !it.fastOnly) } }
        addToggle("Hide Limit", f.hideLimitHit) { engine.updateFilter { it.copy(hideLimitHit = !it.hideLimitHit) } }
        addToggle("Sort: ${f.sortBy.label}", false) { showSortPicker(p) }
        togScroll.addView(togRow)
        root.addView(togScroll)
        root.addView(UiTheme.vSpace(context, 9f))

        val listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        flipsListContainer = listBox
        root.addView(listBox)
        renderScannerListOnly()
    }

    private fun renderScannerListOnly() {
        val p = currentPalette ?: return
        val box = flipsListContainer ?: return
        box.removeAllViews()
        limitLabels.clear()

        val list = controller.flipEngine.getFilteredItems()
        if (list.isEmpty()) {
            val empty = UiTheme.card(context, p, radiusDp = 14f, padDp = 14f)
            empty.addView(
                UiTheme.label(
                    context,
                    "No items match your active filters. Try clearing search or toggling 'Safe TA' / 'Fits Slot' off.",
                    12.5f, p.textSecondary
                )
            )
            box.addView(empty)
            return
        }

        val capped = list.take(50)
        box.addView(
            UiTheme.label(
                context,
                "Showing ${capped.size} of ${list.size} matching items · tap any row for TA chart & simulator",
                11f, p.textMuted, tabular = true
            ).apply { setPadding(0, 0, 0, UiTheme.dp(context, 6f)) }
        )

        for (a in capped) {
            box.addView(scannerItemCard(a, p))
            box.addView(UiTheme.vSpace(context, 7f))
        }
    }

    private fun scannerItemCard(a: AnalyzedItem, p: Palette): View {
        val item = a.item
        val ta = a.technical
        val card = UiTheme.card(context, p, radiusDp = 14f, padDp = 11f)
        card.setOnClickListener {
            FlipDetailDialog.show(context, controller, p, item.id) { onRequestRebuild() }
        }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Score badge
        val scoreCol = when {
            a.limitReached -> p.textMuted
            a.flipScore >= 72 -> p.profit
            a.flipScore >= 48 -> p.accent
            else -> p.warning
        }
        val scoreBadge = UiTheme.label(
            context, a.flipScore.toString(), 12.5f, scoreCol, bold = true, tabular = true
        ).apply {
            gravity = Gravity.CENTER
            background = UiTheme.roundedBg(context, UiTheme.withAlpha(scoreCol, 0x22), 9f, UiTheme.withAlpha(scoreCol, 0x55), 1f)
            val sz = UiTheme.dp(context, 34f)
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 9f) }
        }
        top.addView(scoreBadge)

        val l = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        l.addView(UiTheme.label(context, item.name, 14f, p.textPrimary, bold = true, maxLines = 1))
        val meta = "${item.category.label} · ${GeMath.formatDurationHours(a.roundTripHours)} · Vol ${GeMath.formatCompact(a.totalVol24h)}"
        l.addView(UiTheme.label(context, meta, 11f, p.textMuted, tabular = true, maxLines = 1))
        top.addView(l)

        val (vFg, vBg) = FlipDetailDialog.verdictColors(ta.verdict, p)
        top.addView(UiTheme.chip(context, ta.verdict.label, vBg, vFg, sizeSp = 9.5f, padH = 6f, padV = 3f))
        top.addView(
            ImageView(context).apply {
                setImageResource(if (a.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
                setColorFilter(if (a.isFavorite) p.accent else p.textMuted)
                val sz = UiTheme.dp(context, 28f)
                val pd = UiTheme.dp(context, 5f)
                setPadding(pd, pd, pd, pd)
                layoutParams = LinearLayout.LayoutParams(sz, sz)
                setOnClickListener { controller.flipEngine.toggleFavorite(item.id) }
            }
        )
        card.addView(top)
        card.addView(UiTheme.vSpace(context, 7f))

        val mid = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        mid.addView(metricCell("Buy → Sell", "${GeMath.formatCompact(item.low)}→${GeMath.formatCompact(item.high)}", p.textPrimary, p, weight = 1.45f))
        mid.addView(metricCell("Margin", GeMath.formatSignedGp(a.netMargin), if (a.netMargin >= 0L) p.profit else p.loss, p))
        mid.addView(metricCell("ROI", String.format(Locale.US, "%.1f%%", a.roiPct), if (a.roiPct >= 0) p.profit else p.loss, p, weight = 0.78f))
        mid.addView(metricCell("Max 4h", GeMath.formatCompact(a.maxProfit), if (a.maxProfit >= 0L) p.profit else p.loss, p, weight = 0.9f))
        card.addView(mid)

        if (a.limitReached) {
            card.addView(UiTheme.vSpace(context, 5f))
            val tv = UiTheme.chip(context, "4h Limit: ${GeMath.formatCountdownMs(a.limitRemainingMs)}", p.lossSoft, p.loss, sizeSp = 10f)
            limitLabels.add(item.id to tv)
            card.addView(tv)
        }
        return card
    }

    private fun showSortPicker(p: Palette) {
        val opts = SortOption.entries
        val labels = opts.map { it.label }.toTypedArray()
        val currentIdx = opts.indexOf(controller.flipEngine.filter.sortBy).coerceAtLeast(0)
        val dlgTheme = if (p.isLight) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert
        AlertDialog.Builder(context, dlgTheme)
            .setTitle("Sort GE Items By")
            .setSingleChoiceItems(labels, currentIdx) { dlg, which ->
                controller.flipEngine.updateFilter { it.copy(sortBy = opts[which]) }
                dlg.dismiss()
                onRequestRebuild()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // -------------------------------------------------------------------------
    // SUB-TAB 2: Active GE Slots (8-slot tracker linked to Bond Vault)
    // -------------------------------------------------------------------------
    private fun buildSlotsView(root: LinearLayout, p: Palette) {
        val engine = controller.flipEngine
        val s = engine.settings
        val locked = engine.lockedCapitalGp()
        val free = engine.freeCapitalGp()

        val capCard = UiTheme.card(context, p, radiusDp = 15f, padDp = 13f)
        capCard.addView(UiTheme.sectionHeader(context, p, R.drawable.ic_lock, "CAPITAL ALLOCATION (${engine.slots.size}/${s.maxSlots} SLOTS)"))
        capCard.addView(UiTheme.vSpace(context, 7f))
        capCard.addView(
            CapitalAllocBar(context).apply {
                setData(locked, free, s.reserveGp, p.warning, p.profit, p.f2p, p.surfaceAlt)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 9f))
            }
        )
        capCard.addView(UiTheme.vSpace(context, 7f))
        val cRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        cRow.addView(metricCell("Locked", GeMath.formatCompact(locked), p.warning, p))
        cRow.addView(metricCell("Free", GeMath.formatCompact(free), p.profit, p))
        cRow.addView(metricCell("Reserve", GeMath.formatCompact(s.reserveGp), p.f2p, p))
        capCard.addView(cRow)
        root.addView(capCard)
        root.addView(UiTheme.vSpace(context, 12f))

        if (engine.slots.isEmpty()) {
            val empty = UiTheme.card(context, p, radiusDp = 14f, padDp = 16f)
            empty.addView(
                UiTheme.label(
                    context,
                    "No active GE slots tracked yet. Open any item in the Flips tab and tap 'Add GE Slot' to track offers & credit profits straight into your Bond Vault.",
                    13f, p.textSecondary
                )
            )
            root.addView(empty)
        } else {
            for (slot in engine.slots) {
                root.addView(slotCard(slot, p))
                root.addView(UiTheme.vSpace(context, 8f))
            }
        }

        // Completed Flip History + Profit Bar Chart
        if (engine.ledger.isNotEmpty()) {
            root.addView(UiTheme.vSpace(context, 10f))
            val totalFlipProfit = engine.ledger.sumOf { it.netProfit }
            val lHdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            lHdr.addView(
                UiTheme.label(context, "FLIP LEDGER (${GeMath.formatSignedGp(totalFlipProfit)} gp)", 12.5f, p.textPrimary, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            lHdr.addView(
                UiTheme.label(context, "Clear", 11.5f, p.loss, bold = true).apply {
                    setOnClickListener { engine.clearLedger() }
                }
            )
            root.addView(lHdr)
            root.addView(UiTheme.vSpace(context, 6f))

            val histCard = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f)
            histCard.addView(
                ProfitBarChart(context).apply {
                    setData(engine.ledger.take(14).reversed().map { it.netProfit }, p.profit, p.loss, p.stroke)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(context, 72f))
                }
            )
            histCard.addView(UiTheme.divider(context, p, 8f))
            engine.ledger.take(15).forEachIndexed { idx, rec ->
                if (idx > 0) histCard.addView(UiTheme.divider(context, p, 6f))
                val r = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val l = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                l.addView(UiTheme.label(context, "${rec.itemName} (×${rec.qty})", 13f, p.textPrimary, bold = true, maxLines = 1))
                l.addView(
                    UiTheme.label(
                        context,
                        "${GeMath.formatCompact(rec.buyPrice)} → ${GeMath.formatCompact(rec.sellPrice)} · Tax ${GeMath.formatCompact(rec.taxPaid)}",
                        11f, p.textMuted, tabular = true
                    )
                )
                r.addView(l)
                r.addView(
                    UiTheme.label(
                        context, GeMath.formatSignedGp(rec.netProfit), 13f,
                        if (rec.netProfit >= 0L) p.profit else p.loss, bold = true, tabular = true
                    )
                )
                histCard.addView(r)
            }
            root.addView(histCard)
        }
    }

    private fun slotCard(slot: GeSlot, p: Palette): View {
        val engine = controller.flipEngine
        val live = engine.getLiveItem(slot.itemId)
        val delta = if (live != null && live.low > 0L && live.high > 0L) SlotMarketDelta.compute(slot, live) else null

        val card = UiTheme.card(context, p, radiusDp = 14f, padDp = 12f)
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val l = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        l.addView(UiTheme.label(context, "${slot.itemName} ×${slot.qty}", 14.5f, p.textPrimary, bold = true, maxLines = 1))
        l.addView(
            UiTheme.label(
                context,
                "Invested ${GeMath.formatCompact(slot.invested)} · BE ${GeMath.formatGp(slot.breakEvenSell)}",
                11f, p.textMuted, tabular = true
            )
        )
        top.addView(l)
        val stFg = when (slot.status) {
            SlotStatus.BUYING -> p.f2p
            SlotStatus.SELLING -> p.warning
            SlotStatus.READY -> p.profit
        }
        val stBg = when (slot.status) {
            SlotStatus.BUYING -> p.f2pSoft
            SlotStatus.SELLING -> p.warningSoft
            SlotStatus.READY -> p.profitSoft
        }
        top.addView(UiTheme.chip(context, slot.status.label, stBg, stFg, sizeSp = 10.5f))
        card.addView(top)
        card.addView(UiTheme.vSpace(context, 7f))

        val mid = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        mid.addView(metricCell("Buy", GeMath.formatGp(slot.buyPrice), p.textPrimary, p))
        mid.addView(metricCell("Target Sell", GeMath.formatGp(slot.targetSellPrice), p.textPrimary, p))
        mid.addView(
            metricCell(
                "Est. Net", GeMath.formatSignedGp(slot.expectedProfit),
                if (slot.expectedProfit >= 0L) p.profit else p.loss, p
            )
        )
        card.addView(mid)

        if (delta != null) {
            card.addView(UiTheme.vSpace(context, 5f))
            card.addView(
                UiTheme.label(
                    context,
                    "Live ${GeMath.formatCompact(delta.liveLow)}→${GeMath.formatCompact(delta.liveHigh)} (Buy Δ ${GeMath.formatSignedGp(delta.buyDeltaFromLive)}, Sell Δ ${GeMath.formatSignedGp(delta.sellDeltaFromLive)})",
                    10.5f, p.textMuted, tabular = true
                )
            )
        }

        card.addView(UiTheme.vSpace(context, 8f))
        val btns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (slot.status != SlotStatus.READY) {
            val nextLbl = if (slot.status == SlotStatus.BUYING) "Mark Selling" else "Mark Ready"
            btns.addView(
                UiTheme.iconPillButton(context, p, R.drawable.ic_play, nextLbl, p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11f) {
                    engine.advanceSlotStatus(slot.slotId)
                }
            )
            btns.addView(UiTheme.hSpace(context, 6f))
        }
        btns.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_check, "Complete", p.accentText, p.profit, sizeSp = 11f) {
                BonderDialogs.showGpInput(
                    context, p, "Actual Sell Price (${slot.itemName})", "Price per item", slot.targetSellPrice.toString()
                ) { actualSell ->
                    engine.completeSlot(slot.slotId, actualSell.coerceAtLeast(1L), slot.qty, creditBondVault = true)
                }
            }
        )
        btns.addView(UiTheme.hSpace(context, 6f))
        btns.addView(
            UiTheme.iconButton(context, p, R.drawable.ic_trash, p.loss) {
                engine.removeSlot(slot.slotId)
            }
        )
        card.addView(btns)
        return card
    }

    // -------------------------------------------------------------------------
    // SUB-TAB 3: Old School Bond Timing Advisor + Curated Passive Bond Flips
    // -------------------------------------------------------------------------
    private fun buildBondView(root: LinearLayout, p: Palette) {
        val bond = controller.bondAnalysis()
        val bs = controller.bondState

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
                11.5f, p.textMuted, tabular = true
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

        // Fixed Range vs RSI-14 overlap: wider Range weight + compact formatting + rightMargin
        val compactLow = formatBondShort(bond.rangeLow)
        val compactHigh = formatBondShort(bond.rangeHigh)
        val taRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        taRow.addView(metricCell("Range", "$compactLow–$compactHigh", p.textPrimary, p, weight = 1.65f, endMarginDp = 6f))
        taRow.addView(metricCell("RSI-14", String.format(Locale.US, "%.0f", bond.rsi14), if (bond.rsi14 < 38) p.profit else if (bond.rsi14 > 65) p.warning else p.textPrimary, p, weight = 0.85f))
        taRow.addView(metricCell("Z-Score", String.format(Locale.US, "%.1f", bond.modifiedZScore), if (bond.isAnomaly) p.loss else p.textPrimary, p, weight = 0.85f))
        taRow.addView(metricCell("Trend", String.format(Locale.US, "%+.1f%%", bond.trendSlopePct), if (bond.trendSlopePct <= 0) p.profit else p.warning, p, weight = 0.9f))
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
            ) { controller.redeemBondFromVault() }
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
                ) { gp -> controller.updateBondState { it.copy(bondBuyAlertGp = gp) } }
            }
        )
        bCard.addView(bBtns)
        root.addView(bCard)
        root.addView(UiTheme.vSpace(context, 14f))

        // Quick Curated Passive Bond Flips
        val fHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fHeader.addView(
            UiTheme.sectionHeader(context, p, R.drawable.ic_tab_market, "CURATED BOND FLIPS").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        fHeader.addView(
            UiTheme.filterPill(context, p, if (showOnlySafeBondFlips) "Safe Only" else "All Items", showOnlySafeBondFlips) {
                showOnlySafeBondFlips = !showOnlySafeBondFlips
                renderBondFlipsOnly()
            }
        )
        root.addView(fHeader)
        root.addView(UiTheme.vSpace(context, 8f))

        val catScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val catRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("All", "Runes", "Herbs", "Potions", "Food", "Supplies", "F2P").forEachIndexed { idx, cat ->
            if (idx > 0) catRow.addView(UiTheme.hSpace(context, 6f))
            catRow.addView(
                UiTheme.filterPill(context, p, cat, activeBondCategory == cat) {
                    activeBondCategory = cat
                    renderBondFlipsOnly()
                }
            )
        }
        catScroll.addView(catRow)
        root.addView(catScroll)
        root.addView(UiTheme.vSpace(context, 8f))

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
                val sz = UiTheme.dp(context, 16f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 7f) }
            }
        )
        val searchEt = EditText(context).apply {
            hint = "Filter bond flips…"
            setText(bondFlipQuery)
            setHintTextColor(p.textMuted)
            setTextColor(p.textPrimary)
            textSize = 13f
            background = null
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) = Unit
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val next = s?.toString() ?: ""
                    if (next != bondFlipQuery) {
                        bondFlipQuery = next
                        renderBondFlipsOnly()
                    }
                }
            })
        }
        searchWrap.addView(searchEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(searchWrap)
        root.addView(UiTheme.vSpace(context, 10f))

        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        bondFlipsContainer = box
        root.addView(box)
        renderBondFlipsOnly()
    }

    private fun renderBondFlipsOnly() {
        val p = currentPalette ?: return
        val container = bondFlipsContainer ?: return
        container.removeAllViews()

        val q = bondFlipQuery.trim().lowercase(Locale.US)
        val shown = controller.flipOpportunities().filter { ev ->
            val okSafe = !showOnlySafeBondFlips || ev.isSafe
            val okCat = activeBondCategory == "All" ||
                (activeBondCategory == "F2P" && !ev.def.members) ||
                ev.def.category.equals(activeBondCategory, ignoreCase = true)
            val okQuery = q.isEmpty() ||
                ev.def.name.lowercase(Locale.US).contains(q) ||
                ev.def.category.lowercase(Locale.US).contains(q)
            okSafe && okCat && okQuery
        }

        if (shown.isEmpty()) {
            val empty = UiTheme.card(context, p, radiusDp = 14f, padDp = 14f)
            empty.addView(UiTheme.label(context, "No curated flips match right now. Toggle 'Safe Only' off or switch to the Flips tab for all 500+ items.", 12.5f, p.textSecondary))
            container.addView(empty)
            return
        }

        for (ev in shown.take(25)) {
            container.addView(bondFlipCard(ev, p))
            container.addView(UiTheme.vSpace(context, 8f))
        }
    }

    private fun bondFlipCard(ev: FlipCandidateEval, p: Palette): View {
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
                11f, p.textMuted, tabular = true, maxLines = 1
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
        mid.addView(metricCell("Qty", "${ev.suggestedQty}", p.textSecondary, p, weight = 0.7f))
        mid.addView(metricCell("Est. Profit", Formatters.formatGp(ev.profitPerLimit, showPlus = ev.profitPerLimit > 0L), if (ev.profitPerLimit >= 0L) p.profit else p.loss, p))
        card.addView(mid)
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
        btns.addView(
            UiTheme.iconPillButton(context, p, R.drawable.ic_tab_market, "TA Chart", p.textPrimary, p.surfaceAlt, p.stroke, sizeSp = 11.5f) {
                FlipDetailDialog.show(context, controller, p, ev.def.id) { onRequestRebuild() }
            }
        )
        card.addView(btns)
        return card
    }

    fun tickLimits() {
        val now = System.currentTimeMillis()
        val limits = controller.flipEngine.limits
        for ((itemId, tv) in limitLabels) {
            val rem = ((limits[itemId]?.resetAtMillis ?: 0L) - now).coerceAtLeast(0L)
            tv.text = if (rem <= 0L) "Limit Ready" else "4h Limit: ${GeMath.formatCountdownMs(rem)}"
        }
    }

    private fun formatBondShort(gp: Long): String {
        return when {
            gp >= 1_000_000L -> String.format(Locale.US, "%.1fm", gp / 1_000_000.0)
            gp >= 1_000L -> String.format(Locale.US, "%.0fk", gp / 1_000.0)
            else -> gp.toString()
        }
    }

    private fun metricCell(
        label: String,
        value: String,
        color: Int,
        p: Palette,
        weight: Float = 1f,
        endMarginDp: Float = 0f
    ): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight).apply {
                if (endMarginDp > 0f) rightMargin = UiTheme.dp(context, endMarginDp)
            }
            addView(UiTheme.label(context, label, 10f, p.textMuted, maxLines = 1))
            addView(UiTheme.label(context, value, 12.2f, color, bold = true, tabular = true, maxLines = 1))
        }
    }
}

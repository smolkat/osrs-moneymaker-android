package com.smolkat.osrsmoneymaker.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.smolkat.osrsmoneymaker.R
import com.smolkat.osrsmoneymaker.core.ComputedItemLine
import com.smolkat.osrsmoneymaker.core.ComputedMethod
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.RequirementClassifier
import com.smolkat.osrsmoneymaker.core.SkillReq
import com.smolkat.osrsmoneymaker.core.UnlockStatus
import com.smolkat.osrsmoneymaker.data.AppController

object MethodDetailDialog {
    fun show(
        context: Context,
        controller: AppController,
        palette: Palette,
        methodId: String
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedBg(context, palette.bg, 20f, palette.stroke, 1f)
        }

        var lastPricesTs = controller.pricesUpdatedAt
        lateinit var render: () -> Unit
        val listener: () -> Unit = {
            if (controller.pricesUpdatedAt != lastPricesTs) {
                lastPricesTs = controller.pricesUpdatedAt
                render()
            }
        }

        render = renderBlock@{
            val c = controller.computedById(methodId) ?: run {
                dialog.dismiss()
                return@renderBlock
            }
            val m = c.method
            val isFav = controller.favorites.contains(m.id)
            root.removeAllViews()

            // Top header bar
            val topBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(palette.surface)
                setPadding(
                    UiTheme.dp(context, 16f),
                    UiTheme.dp(context, 12f),
                    UiTheme.dp(context, 10f),
                    UiTheme.dp(context, 12f)
                )
            }
            val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val catColor = UiTheme.categoryColor(m.category, palette)
            titleRow.addView(
                UiTheme.iconBadge(
                    context,
                    UiTheme.categoryIconRes(m.category),
                    catColor,
                    UiTheme.withAlpha(catColor, 0x22),
                    boxDp = 30f,
                    iconDp = 16f,
                    radiusDp = 9f
                )
            )
            titleRow.addView(UiTheme.hSpace(context, 9f))
            titleRow.addView(
                UiTheme.label(context, m.title, 16.5f, palette.textPrimary, bold = true, maxLines = 2),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            titleCol.addView(titleRow)
            val subTags = buildList {
                add(m.category.label)
                add(if (m.members) "Members" else "F2P")
                if (m.inputs.isEmpty() && m.outputs.isEmpty()) add("Wiki Est.")
                if (m.risky) add("Risky")
                if (m.obsolete) add("Obsolete")
            }.joinToString(" • ")
            titleCol.addView(
                UiTheme.label(context, subTags, 11.5f, palette.textMuted).apply {
                    setPadding(0, UiTheme.dp(context, 3f), 0, 0)
                }
            )
            topBar.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            topBar.addView(
                UiTheme.iconButton(
                    context,
                    palette,
                    if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                    tint = if (isFav) palette.accent else palette.textMuted
                ) {
                    controller.toggleFavorite(m.id)
                    render()
                }
            )
            topBar.addView(
                UiTheme.iconButton(context, palette, R.drawable.ic_close, palette.textSecondary) {
                    dialog.dismiss()
                }
            )
            root.addView(topBar)
            root.addView(UiTheme.divider(context, palette))

            val scroll = ScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
            }
            val body = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(
                    UiTheme.dp(context, 14f),
                    UiTheme.dp(context, 14f),
                    UiTheme.dp(context, 14f),
                    UiTheme.dp(context, 18f)
                )
            }

            // Hero Profit Card
            body.addView(buildHeroCard(context, palette, c, controller.settings.priceMode.label))

            // Interactive KPH adjuster (hourly guides) + Bond micro-session launcher
            if (m.kind != GuideKind.RECURRING) {
                body.addView(buildBondMicroSessionCard(context, controller, palette, c) {
                    dialog.dismiss()
                })
                body.addView(buildKphAdjuster(context, controller, palette, c) { render() })
            } else {
                body.addView(buildRecurringActions(context, controller, palette, c) { render() })
            }

            // Requirements Card
            body.addView(buildRequirementsCard(context, controller, palette, c))

            // Inputs Card
            if (c.inputLines.isNotEmpty()) {
                body.addView(
                    buildItemsCard(
                        context,
                        palette,
                        if (m.kind == GuideKind.RECURRING) "Inputs per run" else "Inputs / hr",
                        Formatters.formatGp(c.inputCostPerHour, suffix = " gp"),
                        palette.loss,
                        c.inputLines,
                        isOutput = false,
                        isRecurring = m.kind == GuideKind.RECURRING
                    )
                )
            }

            // Outputs Card
            if (c.outputLines.isNotEmpty()) {
                body.addView(
                    buildItemsCard(
                        context,
                        palette,
                        if (m.kind == GuideKind.RECURRING) "Outputs per run (gross)" else "Outputs / hr (gross)",
                        Formatters.formatGp(c.grossOutputPerHour, suffix = " gp"),
                        palette.profit,
                        c.outputLines,
                        isOutput = true,
                        isRecurring = m.kind == GuideKind.RECURRING
                    )
                )
            }

            // XP Rates Card
            if (m.xpRates.isNotEmpty()) {
                body.addView(buildXpCard(context, palette, c))
            }

            // Guide Summary Card
            if (m.details.isNotBlank() || m.location.isNotBlank()) {
                body.addView(buildSummaryCard(context, palette, c))
            }

            // Open on OSRS Wiki button
            body.addView(
                UiTheme.primaryButton(context, palette, "Open Full Guide on OSRS Wiki") {
                    val encoded = Uri.encode(m.wikiTitle.replace(' ', '_'), "/:()'!")
                    val url = "https://oldschool.runescape.wiki/w/$encoded"
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }.onFailure {
                        Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = UiTheme.dp(context, 10f)
                    }
                }
            )

            scroll.addView(body)
            root.addView(scroll)
        }

        render()
        controller.addListener(listener)
        val dm = context.resources.displayMetrics
        dialog.setContentView(
            root,
            ViewGroup.LayoutParams((dm.widthPixels * 0.96f).toInt(), (dm.heightPixels * 0.90f).toInt())
        )
        dialog.setOnDismissListener { controller.removeListener(listener) }
        dialog.show()
    }

    private fun buildBondMicroSessionCard(
        context: Context,
        controller: AppController,
        palette: Palette,
        c: ComputedMethod,
        onStartedTimer: () -> Unit
    ): LinearLayout {
        val m = c.method
        val box = card(context, palette)
        box.addView(UiTheme.sectionHeader(context, palette, R.drawable.ic_tab_bonder, "BOND MICRO-SESSION"))
        val p15 = (c.netProfitPerHour / 4.0).toLong()
        val p30 = (c.netProfitPerHour / 2.0).toLong()
        val pMin = (c.netProfitPerHour / 60.0).toLong()
        box.addView(
            UiTheme.label(
                context,
                "${Formatters.formatGp(pMin)}/min  •  15m: ${Formatters.formatGp(p15, showPlus = p15 > 0)}  •  30m: ${Formatters.formatGp(p30, showPlus = p30 > 0)}",
                12f,
                palette.textSecondary,
                tabular = true
            ).apply {
                setPadding(0, UiTheme.dp(context, 6f), 0, UiTheme.dp(context, 9f))
            }
        )
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(
            UiTheme.iconPillButton(
                context, palette, R.drawable.ic_play, "Start 15m Timer",
                palette.accentText, palette.accent, sizeSp = 12f
            ) {
                controller.startMmgMicroSession(c, 15.0)
                Toast.makeText(context, "15m timer started! Check Bonder tab.", Toast.LENGTH_SHORT).show()
                onStartedTimer()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                rightMargin = UiTheme.dp(context, 6f)
            }
        )
        row.addView(
            UiTheme.iconPillButton(
                context, palette, R.drawable.ic_check, "Log 15m",
                palette.textPrimary, palette.surfaceAlt, palette.stroke, sizeSp = 12f
            ) {
                controller.logManualProfit(m.title, p15.coerceAtLeast(0L), 15.0, isPassive = false)
                Toast.makeText(context, "Logged ${Formatters.formatGp(p15)} to Bond Vault!", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        box.addView(row)
        return box
    }

    private fun card(context: Context, palette: Palette): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedBg(context, palette.surface, 16f, palette.stroke, 1f)
            setPadding(
                UiTheme.dp(context, 14f),
                UiTheme.dp(context, 12f),
                UiTheme.dp(context, 14f),
                UiTheme.dp(context, 12f)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = UiTheme.dp(context, 10f)
            }
        }
    }

    private fun buildHeroCard(
        context: Context,
        palette: Palette,
        c: ComputedMethod,
        priceModeLabel: String
    ): LinearLayout {
        val m = c.method
        val box = card(context, palette)

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mainVal = if (m.kind == GuideKind.RECURRING) c.netProfitPerRun else c.netProfitPerHour
        val unitSuffix = if (m.kind == GuideKind.RECURRING) " gp/run" else " gp/hr"
        val profitColor = when {
            mainVal > 0L -> palette.profit
            mainVal < 0L -> palette.loss
            else -> palette.textSecondary
        }

        val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        left.addView(
            UiTheme.label(context, "DYNAMIC PROFIT ($priceModeLabel)", 10.5f, palette.textMuted, bold = true)
        )
        left.addView(
            UiTheme.label(context, Formatters.formatGp(mainVal, showPlus = mainVal > 0, suffix = unitSuffix), 26f, profitColor, bold = true, tabular = true).apply {
                setPadding(0, UiTheme.dp(context, 2f), 0, 0)
            }
        )
        if (m.kind == GuideKind.RECURRING) {
            left.addView(
                UiTheme.label(
                    context,
                    "Effective: ${Formatters.formatGp(c.effectiveProfitPerHour, suffix = " gp/hr")} • ${Formatters.formatDurationMinutes(m.activityMinutes)} active",
                    12f,
                    palette.textSecondary,
                    tabular = true
                ).apply { setPadding(0, UiTheme.dp(context, 3f), 0, 0) }
            )
        } else if (c.profitDeltaVsWiki != 0L) {
            val deltaColor = if (c.profitDeltaVsWiki > 0L) palette.profit else palette.loss
            left.addView(
                UiTheme.label(
                    context,
                    "${Formatters.formatGp(c.profitDeltaVsWiki, showPlus = true, suffix = "/hr")} vs wiki snapshot (${Formatters.formatGp(m.wikiProfit)})",
                    11.5f,
                    deltaColor,
                    tabular = true
                ).apply { setPadding(0, UiTheme.dp(context, 3f), 0, 0) }
            )
        }
        topRow.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Effort badge
        val efColor = when (m.effort) {
            EffortLevel.LOW -> palette.profit
            EffortLevel.MODERATE -> palette.warning
            EffortLevel.HIGH -> palette.loss
            EffortLevel.UNKNOWN -> palette.textSecondary
        }
        topRow.addView(
            UiTheme.chip(
                context,
                m.effort.label,
                UiTheme.withAlpha(efColor, 0x24),
                efColor,
                sizeSp = 11f,
                padH = 10f,
                padV = 5f
            )
        )
        box.addView(topRow)

        // Canvas Breakdown Bar
        val bar = ProfitBreakdownBar(context).apply {
            setValues(
                net = mainVal.coerceAtLeast(0L),
                tax = c.taxPerHour,
                input = c.inputCostPerHour,
                profitColor = palette.profit,
                taxColor = palette.warning,
                inputColor = palette.loss,
                trackColor = palette.surfaceAlt
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiTheme.dp(context, 10f)
            ).apply {
                topMargin = UiTheme.dp(context, 12f)
                bottomMargin = UiTheme.dp(context, 10f)
            }
        }
        box.addView(bar)

        // 4 stat pills
        val statRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun addStat(title: String, value: String, color: Int) {
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiTheme.roundedBg(context, palette.surfaceAlt, 10f)
                setPadding(UiTheme.dp(context, 8f), UiTheme.dp(context, 7f), UiTheme.dp(context, 8f), UiTheme.dp(context, 7f))
            }
            col.addView(UiTheme.label(context, title, 10f, palette.textMuted, bold = true, maxLines = 1))
            col.addView(
                UiTheme.label(context, value, 12.5f, color, bold = true, tabular = true, maxLines = 1).apply {
                    setPadding(0, UiTheme.dp(context, 2f), 0, 0)
                }
            )
            statRow.addView(
                col,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = UiTheme.dp(context, 5f)
                }
            )
        }
        addStat("INPUTS", Formatters.formatGp(c.inputCostPerHour), palette.loss)
        addStat("GE TAX", Formatters.formatGp(c.taxPerHour), palette.warning)
        addStat("ROI", if (c.inputCostPerHour > 0L) Formatters.formatPercent(c.roiPercent) else "∞", palette.accent)
        addStat("LIVE DATA", "${(c.liveCoverage * 100f).toInt()}%", palette.textPrimary)
        box.addView(statRow)

        return box
    }

    private fun buildKphAdjuster(
        context: Context,
        controller: AppController,
        palette: Palette,
        c: ComputedMethod,
        onChanged: () -> Unit
    ): LinearLayout {
        val m = c.method
        val box = card(context, palette)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            UiTheme.label(context, m.kphName.ifBlank { "Rate per hour" }.uppercase(), 11f, palette.textMuted, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (c.hasCustomKph) {
            header.addView(
                UiTheme.label(context, "Reset (${Formatters.formatQty(m.kph)})", 11.5f, palette.accent, bold = true).apply {
                    setOnClickListener {
                        controller.setCustomKph(m.id, null)
                        onChanged()
                    }
                }
            )
        }
        box.addView(header)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiTheme.dp(context, 8f) }
        }
        fun stepBtn(label: String, factor: Double) =
            UiTheme.secondaryButton(context, palette, label) {
                val next = (c.activeKph * factor).coerceIn(0.1, 100_000.0)
                controller.setCustomKph(m.id, kotlin.math.round(next * 10.0) / 10.0)
                onChanged()
            }

        row.addView(stepBtn("-10%", 0.90), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val valueTv = UiTheme.label(
            context,
            Formatters.formatQty(c.activeKph),
            18f,
            if (c.hasCustomKph) palette.accent else palette.textPrimary,
            bold = true,
            tabular = true
        ).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                val edit = EditText(context).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setText(Formatters.formatQty(c.activeKph).replace(",", ""))
                    setSelection(text.length)
                }
                android.app.AlertDialog.Builder(context)
                    .setTitle("Custom ${m.kphName}")
                    .setView(edit)
                    .setPositiveButton("Set") { _, _ ->
                        val parsed = edit.text.toString().toDoubleOrNull()
                        if (parsed != null && parsed > 0.0) {
                            controller.setCustomKph(m.id, parsed)
                            onChanged()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        row.addView(valueTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(stepBtn("+10%", 1.10), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(row)
        box.addView(
            UiTheme.label(
                context,
                "Tap the number to enter your exact personal rate.",
                10.5f,
                palette.textMuted
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiTheme.dp(context, 6f), 0, 0)
            }
        )
        return box
    }

    private fun buildRecurringActions(
        context: Context,
        controller: AppController,
        palette: Palette,
        c: ComputedMethod,
        onChanged: () -> Unit
    ): LinearLayout {
        val m = c.method
        val box = card(context, palette)
        val lastDone = controller.recurringDoneAt[m.id] ?: 0L
        val cdMillis = (m.recurrenceHours * 3_600_000.0).toLong()
        val remaining = if (lastDone > 0L && cdMillis > 0L) (lastDone + cdMillis) - System.currentTimeMillis() else 0L

        box.addView(
            UiTheme.label(
                context,
                "COOLDOWN: ${Formatters.formatCooldownHours(m.recurrenceHours)} • ${if (remaining > 0) Formatters.formatCountdownMillis(remaining) else "Ready now!"}",
                12f,
                if (remaining > 0) palette.warning else palette.profit,
                bold = true,
                tabular = true
            )
        )
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiTheme.dp(context, 8f) }
        }
        row.addView(
            UiTheme.primaryButton(context, palette, "Mark Run Complete") {
                controller.markRecurringDone(m.id)
                onChanged()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                rightMargin = UiTheme.dp(context, 8f)
            }
        )
        row.addView(
            UiTheme.secondaryButton(context, palette, "Reset Timer") {
                controller.clearRecurringDone(m.id)
                onChanged()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        box.addView(row)
        return box
    }

    private fun buildRequirementsCard(
        context: Context,
        controller: AppController,
        palette: Palette,
        c: ComputedMethod
    ): LinearLayout {
        val m = c.method
        val profile = controller.profile
        val box = card(context, palette)
        val statusColor = when (c.unlockStatus) {
            UnlockStatus.UNLOCKED -> palette.profit
            UnlockStatus.REC_MISSING -> palette.f2p
            UnlockStatus.ALMOST_THERE -> palette.warning
            UnlockStatus.LOCKED -> palette.loss
        }
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(
            UiTheme.label(context, "REQUIREMENTS", 11f, palette.textMuted, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        hdr.addView(UiTheme.chip(context, c.unlockStatus.label, UiTheme.withAlpha(statusColor, 0x24), statusColor))
        box.addView(hdr)

        fun renderSkillGrid(title: String, list: List<SkillReq>, isRecSection: Boolean) {
            if (list.isEmpty()) return
            val hasOr = list.any { it.isOr }
            val labelText = if (hasOr && !isRecSection) "$title (ANY 1 OF OR-GROUP)" else title
            box.addView(
                UiTheme.label(context, labelText, 10f, palette.textMuted, bold = true).apply {
                    setPadding(0, UiTheme.dp(context, 10f), 0, UiTheme.dp(context, 4f))
                }
            )
            var row: LinearLayout? = null
            list.forEachIndexed { idx, req ->
                if (idx % 2 == 0) {
                    row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = UiTheme.dp(context, 5f) }
                    }
                    box.addView(row)
                }
                val current = profile.levelOf(req.skill)
                val met = current >= req.level
                val deficit = (req.level - current).coerceAtLeast(0)
                val fg = when {
                    met -> palette.profit
                    isRecSection -> palette.warning
                    deficit <= 5 -> palette.warning
                    else -> palette.loss
                }
                val prefix = if (req.isOr && !isRecSection) "OR " else ""
                val badge = "$prefix${req.skill.shortName} $current/${req.level}${if (met) " ✓" else ""}"
                row?.addView(
                    UiTheme.chip(
                        context,
                        badge,
                        UiTheme.withAlpha(fg, if (isRecSection) 0x16 else 0x20),
                        fg,
                        borderColor = if (isRecSection) UiTheme.withAlpha(fg, 0x55) else 0,
                        sizeSp = 11.5f,
                        padH = 8f,
                        padV = 6f,
                        radiusDp = 9f
                    ),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx % 2 == 0) rightMargin = UiTheme.dp(context, 6f)
                    }
                )
            }
            if (list.size % 2 != 0) {
                row?.addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f))
            }
        }

        val reqSkills = m.skills.filter { !it.recommended }
        val recSkills = m.skills.filter { it.recommended }
        if (reqSkills.isEmpty() && recSkills.isEmpty()) {
            box.addView(
                UiTheme.label(context, "No skill level requirements.", 12.5f, palette.textSecondary).apply {
                    setPadding(0, UiTheme.dp(context, 6f), 0, 0)
                }
            )
        } else {
            renderSkillGrid("REQUIRED SKILLS (YOUR / REQ)", reqSkills, isRecSection = false)
            renderSkillGrid("RECOMMENDED SKILLS", recSkills, isRecSection = true)
        }

        // Consistent structured Quests section
        box.addView(
            UiTheme.label(context, "QUESTS", 10f, palette.textMuted, bold = true).apply {
                setPadding(0, UiTheme.dp(context, 10f), 0, UiTheme.dp(context, 4f))
            }
        )
        if (m.quests.isEmpty()) {
            box.addView(
                UiTheme.label(context, "No quests required.", 12f, palette.textSecondary)
            )
        } else {
            val classified = m.quests.map { RequirementClassifier.classifyQuest(it) }
                .sortedBy { if (it.isOptional) 1 else 0 }
            for (pq in classified) {
                val qRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    setPadding(0, UiTheme.dp(context, 3f), 0, UiTheme.dp(context, 3f))
                }
                val qTag = if (pq.isOptional) "REC" else "REQ"
                val qColor = if (pq.isOptional) palette.warning else palette.p2p
                qRow.addView(
                    UiTheme.chip(
                        context,
                        qTag,
                        UiTheme.withAlpha(qColor, 0x24),
                        qColor,
                        sizeSp = 9.5f,
                        padH = 6f,
                        padV = 2f
                    ),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        rightMargin = UiTheme.dp(context, 7f)
                        topMargin = UiTheme.dp(context, 1f)
                    }
                )
                qRow.addView(
                    UiTheme.label(context, pq.text, 12.2f, palette.textSecondary),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                box.addView(qRow)
            }
        }

        fun addTextList(label: String, items: List<String>) {
            if (items.isEmpty()) return
            box.addView(
                UiTheme.label(context, label, 10f, palette.textMuted, bold = true).apply {
                    setPadding(0, UiTheme.dp(context, 10f), 0, UiTheme.dp(context, 3f))
                }
            )
            box.addView(
                UiTheme.label(context, items.joinToString("\n") { "• $it" }, 12.2f, palette.textSecondary).apply {
                    setLineSpacing(UiTheme.dp(context, 2f).toFloat(), 1.05f)
                }
            )
        }
        addTextList("RECOMMENDED ITEMS", m.items)
        addTextList("OTHER / DIARIES", m.other)
        return box
    }

    private fun buildItemsCard(
        context: Context,
        palette: Palette,
        title: String,
        totalLabel: String,
        accentColor: Int,
        lines: List<ComputedItemLine>,
        isOutput: Boolean,
        isRecurring: Boolean
    ): LinearLayout {
        val box = card(context, palette)
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = UiTheme.dp(context, 6f) }
        }
        hdr.addView(
            UiTheme.label(context, title.uppercase(), 11f, palette.textMuted, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        hdr.addView(UiTheme.label(context, totalLabel, 13f, accentColor, bold = true, tabular = true))
        box.addView(hdr)

        val shown = lines.take(18)
        for ((idx, line) in shown.withIndex()) {
            if (idx > 0) box.addView(UiTheme.divider(context, palette))
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, UiTheme.dp(context, 7f), 0, UiTheme.dp(context, 7f))
            }
            val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val liveDot = if (line.isLive) "● " else "○ "
            left.addView(
                UiTheme.label(
                    context,
                    "${Formatters.formatQty(line.qtyPerHour)} × ${line.flow.name}",
                    12.5f,
                    palette.textPrimary,
                    bold = false,
                    tabular = true,
                    maxLines = 1
                )
            )
            val sub = buildString {
                append(liveDot)
                append(Formatters.formatGp(line.unitPrice))
                append(" ea")
                if (!isRecurring && !line.flow.perKill) append(" • fixed/hr")
                if (isOutput && line.flow.taxExempt) append(" • tax-free")
                else if (isOutput && line.totalTaxPerHour > 0L) append(" • -${Formatters.formatGp(line.totalTaxPerHour)} tax")
            }
            left.addView(
                UiTheme.label(
                    context,
                    sub,
                    10.5f,
                    if (line.isLive) palette.textMuted else palette.warning,
                    tabular = true
                ).apply { setPadding(0, UiTheme.dp(context, 2f), 0, 0) }
            )
            r.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(
                UiTheme.label(
                    context,
                    Formatters.formatGp(line.totalValuePerHour),
                    12.5f,
                    palette.textPrimary,
                    bold = true,
                    tabular = true
                )
            )
            box.addView(r)
        }
        if (lines.size > shown.size) {
            box.addView(
                UiTheme.label(context, "+ ${lines.size - shown.size} more drops", 11f, palette.textMuted).apply {
                    setPadding(0, UiTheme.dp(context, 6f), 0, 0)
                }
            )
        }
        return box
    }

    private fun buildXpCard(context: Context, palette: Palette, c: ComputedMethod): LinearLayout {
        val box = card(context, palette)
        box.addView(UiTheme.label(context, "EXPERIENCE RATES", 11f, palette.textMuted, bold = true))
        val scale = if (c.method.kph > 0.0) c.activeKph / c.method.kph else 1.0
        for (xp in c.method.xpRates) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, UiTheme.dp(context, 7f), 0, UiTheme.dp(context, 2f))
            }
            val emb = SkillEmblemView(context).apply {
                configure(xp.skill.shortName, xp.skill.colorHex)
                val sz = UiTheme.dp(context, 24f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(context, 8f) }
            }
            row.addView(emb)
            row.addView(
                UiTheme.label(context, xp.skill.displayName, 13f, palette.textPrimary, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(
                UiTheme.label(
                    context,
                    Formatters.formatXp((xp.xpPerHour * scale).toLong()),
                    12.5f,
                    palette.accent,
                    bold = true,
                    tabular = true
                )
            )
            box.addView(row)
        }
        return box
    }

    private fun buildSummaryCard(context: Context, palette: Palette, c: ComputedMethod): LinearLayout {
        val box = card(context, palette)
        box.addView(UiTheme.label(context, "GUIDE NOTES", 11f, palette.textMuted, bold = true))
        if (c.method.location.isNotBlank()) {
            box.addView(
                UiTheme.label(context, "Location: ${c.method.location}", 12.5f, palette.accent, bold = true).apply {
                    setPadding(0, UiTheme.dp(context, 6f), 0, UiTheme.dp(context, 4f))
                }
            )
        }
        if (c.method.details.isNotBlank()) {
            box.addView(
                UiTheme.label(context, c.method.details, 12.5f, palette.textSecondary).apply {
                    setLineSpacing(UiTheme.dp(context, 2f).toFloat(), 1.1f)
                }
            )
        }
        return box
    }
}

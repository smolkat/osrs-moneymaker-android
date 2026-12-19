package com.smolkat.osrsmoneymaker.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.FilterState
import com.smolkat.osrsmoneymaker.core.LevelFilterMode
import com.smolkat.osrsmoneymaker.core.MethodCategory
import com.smolkat.osrsmoneymaker.core.SortMode

object FilterDialog {
    fun show(
        context: Context,
        palette: Palette,
        initial: FilterState,
        onApply: (FilterState) -> Unit
    ) {
        var state = initial
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedBg(context, palette.surface, 20f, palette.stroke, 1f)
            setPadding(
                UiTheme.dp(context, 18f),
                UiTheme.dp(context, 16f),
                UiTheme.dp(context, 18f),
                UiTheme.dp(context, 16f)
            )
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            UiTheme.label(context, "Smart Filters & Sort", 18f, palette.textPrimary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            UiTheme.label(context, "Reset", 13f, palette.accent, bold = true).apply {
                setPadding(UiTheme.dp(context, 10f), UiTheme.dp(context, 6f), UiTheme.dp(context, 4f), UiTheme.dp(context, 6f))
                setOnClickListener {
                    onApply(FilterState())
                    dialog.dismiss()
                }
            }
        )
        root.addView(header)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = UiTheme.dp(context, 10f)
                bottomMargin = UiTheme.dp(context, 10f)
            }
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun rebuildBody() {
            body.removeAllViews()

            fun sectionTitle(txt: String) {
                body.addView(
                    UiTheme.label(context, txt, 12f, palette.textMuted, bold = true).apply {
                        setPadding(0, UiTheme.dp(context, 14f), 0, UiTheme.dp(context, 8f))
                    }
                )
            }

            fun chipRows(items: List<Triple<String, Boolean, () -> Unit>>, perRow: Int = 3) {
                var row: LinearLayout? = null
                items.forEachIndexed { idx, (label, selected, click) ->
                    if (idx % perRow == 0) {
                        row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply {
                                bottomMargin = UiTheme.dp(context, 6f)
                            }
                        }
                        body.addView(row)
                    }
                    val pill = UiTheme.filterPill(context, palette, label, selected) {
                        click()
                        rebuildBody()
                    }
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx % perRow < perRow - 1) rightMargin = UiTheme.dp(context, 6f)
                    }
                    row?.addView(pill, lp)
                }
                val rem = items.size % perRow
                if (rem != 0) {
                    repeat(perRow - rem) {
                        row?.addView(
                            android.view.View(context),
                            LinearLayout.LayoutParams(0, 1, 1f)
                        )
                    }
                }
            }

            // Sort mode
            sectionTitle("SORT BY")
            chipRows(
                SortMode.entries.map { mode ->
                    Triple(mode.label, state.sortMode == mode) {
                        state = state.copy(sortMode = mode)
                    }
                },
                perRow = 3
            )

            // Character level filter
            sectionTitle("CHARACTER LEVEL MATCH")
            chipRows(
                LevelFilterMode.entries.map { lm ->
                    Triple(lm.label, state.levelMode == lm) {
                        state = state.copy(levelMode = lm)
                    }
                },
                perRow = 3
            )

            // Effort level multi-select
            sectionTitle("EFFORT LEVEL (MULTI-SELECT)")
            val effortOptions = listOf(
                EffortLevel.LOW to "Low / AFK",
                EffortLevel.MODERATE to "Moderate",
                EffortLevel.HIGH to "High"
            )
            chipRows(
                effortOptions.map { (ef, lbl) ->
                    Triple(lbl, state.allowedEfforts.contains(ef)) {
                        val next = HashSet(state.allowedEfforts)
                        if (!next.add(ef)) {
                            if (next.size > 1) next.remove(ef)
                        }
                        state = state.copy(allowedEfforts = next)
                    }
                },
                perRow = 3
            )

            // Category
            sectionTitle("CATEGORY")
            chipRows(
                MethodCategory.entries.map { cat ->
                    Triple(cat.label, state.category == cat) {
                        state = state.copy(category = cat)
                    }
                },
                perRow = 3
            )

            // Startup GP Cap
            sectionTitle("MAX STARTUP CAPITAL / HR")
            val caps = listOf(
                0L to "Any",
                500_000L to "≤ 500k",
                2_000_000L to "≤ 2m",
                10_000_000L to "≤ 10m"
            )
            chipRows(
                caps.map { (cap, lbl) ->
                    Triple(lbl, state.maxStartupGp == cap) {
                        state = state.copy(maxStartupGp = cap)
                    }
                },
                perRow = 4
            )

            // Toggles
            sectionTitle("VISIBILITY")
            fun addSwitch(title: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
                val r = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, UiTheme.dp(context, 7f), 0, UiTheme.dp(context, 7f))
                }
                r.addView(
                    UiTheme.label(context, title, 13.5f, palette.textPrimary),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                val sw = Switch(context).apply {
                    isChecked = checked
                    setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
                }
                r.addView(sw)
                body.addView(r)
            }

            addSwitch("Free-to-play only", state.f2pOnly) { state = state.copy(f2pOnly = it) }
            addSwitch("Favorites only", state.favoritesOnly) { state = state.copy(favoritesOnly = it) }
            addSwitch("Profitable methods only", state.profitableOnly) { state = state.copy(profitableOnly = it) }
            addSwitch("Hide obsolete wiki guides", state.hideObsolete) { state = state.copy(hideObsolete = it) }
            addSwitch("Hide risky / Wilderness guides", state.hideRisky) { state = state.copy(hideRisky = it) }
            addSwitch("Hide untradeable-supply guides", state.hideUntradeable) { state = state.copy(hideUntradeable = it) }
        }

        rebuildBody()
        scroll.addView(body)
        root.addView(scroll)

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(
            UiTheme.secondaryButton(context, palette, "Cancel") { dialog.dismiss() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = UiTheme.dp(context, 8f)
            }
        )
        actions.addView(
            UiTheme.primaryButton(context, palette, "Apply Filters") {
                onApply(state)
                dialog.dismiss()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f)
        )
        root.addView(actions)

        val dm = context.resources.displayMetrics
        val dialogWidth = (dm.widthPixels * 0.94f).toInt()
        val maxHeight = (dm.heightPixels * 0.86f).toInt()
        dialog.setContentView(root, ViewGroup.LayoutParams(dialogWidth, maxHeight))
        dialog.show()
    }
}

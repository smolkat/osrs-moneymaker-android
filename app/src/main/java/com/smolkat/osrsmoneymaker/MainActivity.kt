package com.smolkat.osrsmoneymaker

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.smolkat.osrsmoneymaker.core.AccentPalette
import com.smolkat.osrsmoneymaker.core.ComputedMethod
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.LevelFilterMode
import com.smolkat.osrsmoneymaker.core.MethodCategory
import com.smolkat.osrsmoneymaker.core.MethodFilterEngine
import com.smolkat.osrsmoneymaker.core.PriceMode
import com.smolkat.osrsmoneymaker.core.RequirementClassifier
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.SortMode
import com.smolkat.osrsmoneymaker.core.ThemeMode
import com.smolkat.osrsmoneymaker.core.UnlockStatus
import com.smolkat.osrsmoneymaker.data.AppController
import com.smolkat.osrsmoneymaker.ui.FilterDialog
import com.smolkat.osrsmoneymaker.ui.MethodDetailDialog
import com.smolkat.osrsmoneymaker.ui.Palette
import com.smolkat.osrsmoneymaker.ui.ProgressPillBar
import com.smolkat.osrsmoneymaker.ui.SkillEmblemView
import com.smolkat.osrsmoneymaker.ui.UiTheme

class MainActivity : Activity() {
    private enum class Tab(val label: String, val iconRes: Int) {
        EXPLORE("Explore", R.drawable.ic_explore),
        CHARACTER("Character", R.drawable.ic_character),
        RECURRING("Recurring", R.drawable.ic_recurring),
        SETTINGS("Settings", R.drawable.ic_settings)
    }

    private lateinit var controller: AppController
    private lateinit var palette: Palette
    private lateinit var rootFrame: FrameLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var navBar: LinearLayout

    private var activeTab: Tab = Tab.EXPLORE
    private var lastThemeSignature: String = ""

    // Explore cached views for smooth incremental updates (avoid killing EditText focus!)
    private var exploreAdapter: MethodListAdapter? = null
    private var exploreStatusTv: TextView? = null
    private var exploreSummaryTv: TextView? = null
    private var exploreChipBar: LinearLayout? = null
    private var exploreSearchEt: EditText? = null
    private var exploreRefreshBtn: ImageView? = null
    private var exploreListView: ListView? = null
    private var exploreEmptyTv: TextView? = null
    private var exploreModePill: TextView? = null

    // Recurring timer tick handler
    private val tickHandler = Handler(Looper.getMainLooper())
    private var recurringContainer: LinearLayout? = null
    private val tickRunnable = object : Runnable {
        override fun run() {
            if (activeTab == Tab.RECURRING) {
                populateRecurringTab()
                tickHandler.postDelayed(this, 1000L)
            }
        }
    }

    private val stateListener: () -> Unit = {
        onStateChanged()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = AppController(this)
        palette = UiTheme.resolve(this, controller.settings.themeMode, controller.settings.accent)
        lastThemeSignature = "${controller.settings.themeMode}|${controller.settings.accent}"

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(palette.bg)
        }
        val mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        contentHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiTheme.dp(this@MainActivity, 62f)
            )
        }
        mainColumn.addView(contentHost)
        mainColumn.addView(navBar)
        rootFrame.addView(mainColumn)
        setContentView(rootFrame)

        applyEdgeToEdgeInsets()
        applySystemBarsTheme()
        rebuildNavBar()
        renderActiveTab()

        controller.addListener(stateListener)
        controller.initialize()
    }

    override fun onResume() {
        super.onResume()
        if (activeTab == Tab.RECURRING) {
            tickHandler.removeCallbacks(tickRunnable)
            tickHandler.post(tickRunnable)
        }
    }

    override fun onPause() {
        super.onPause()
        tickHandler.removeCallbacks(tickRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        tickHandler.removeCallbacks(tickRunnable)
        controller.removeListener(stateListener)
        controller.shutdown()
    }

    @Suppress("DEPRECATION")
    private fun applyEdgeToEdgeInsets() {
        rootFrame.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                top = sys.top
                bottom = maxOf(sys.bottom, ime.bottom)
            } else {
                top = insets.systemWindowInsetTop
                bottom = insets.systemWindowInsetBottom
            }
            v.setPadding(0, top, 0, bottom)
            insets
        }
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarsTheme() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = palette.navBg
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val ctrl = window.insetsController
            val lightFlag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            ctrl?.setSystemBarsAppearance(if (palette.isLight) lightFlag else 0, lightFlag)
        } else {
            var flags = window.decorView.systemUiVisibility
            flags = if (palette.isLight) {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            } else {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
            window.decorView.systemUiVisibility = flags
        }
    }

    private fun onStateChanged() {
        if (controller.lastStatusMessage.isNotEmpty()) {
            Toast.makeText(this, controller.lastStatusMessage, Toast.LENGTH_SHORT).show()
            controller.clearMessages()
        } else if (controller.lastErrorMessage.isNotEmpty()) {
            Toast.makeText(this, controller.lastErrorMessage, Toast.LENGTH_LONG).show()
            controller.clearMessages()
        }

        val themeSig = "${controller.settings.themeMode}|${controller.settings.accent}"
        if (themeSig != lastThemeSignature) {
            lastThemeSignature = themeSig
            palette = UiTheme.resolve(this, controller.settings.themeMode, controller.settings.accent)
            rootFrame.setBackgroundColor(palette.bg)
            applySystemBarsTheme()
            rebuildNavBar()
            renderActiveTab()
            return
        }

        when (activeTab) {
            Tab.EXPLORE -> updateExploreInPlace()
            Tab.CHARACTER -> renderCharacterTab()
            Tab.RECURRING -> populateRecurringTab()
            Tab.SETTINGS -> renderSettingsTab()
        }
    }

    private fun switchTab(tab: Tab) {
        if (activeTab == tab) return
        activeTab = tab
        tickHandler.removeCallbacks(tickRunnable)
        rebuildNavBar()
        renderActiveTab()
        if (tab == Tab.RECURRING) {
            tickHandler.postDelayed(tickRunnable, 1000L)
        }
    }

    private fun rebuildNavBar() {
        navBar.removeAllViews()
        navBar.setBackgroundColor(palette.navBg)
        navBar.elevation = UiTheme.dp(this, 8f).toFloat()

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        wrap.addView(UiTheme.divider(this, palette))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        for (tab in Tab.entries) {
            val selected = tab == activeTab
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                background = UiTheme.rippleBg(
                    this@MainActivity,
                    Color.TRANSPARENT,
                    palette.ripple,
                    12f
                )
                setOnClickListener { switchTab(tab) }
            }
            val iconTint = if (selected) palette.accent else palette.textMuted
            val iv = ImageView(this).apply {
                setImageResource(tab.iconRes)
                setColorFilter(iconTint)
                val sz = UiTheme.dp(this@MainActivity, 21f)
                layoutParams = LinearLayout.LayoutParams(sz, sz)
            }
            val tv = UiTheme.label(
                this,
                tab.label,
                10.5f,
                iconTint,
                bold = selected,
                maxLines = 1
            ).apply {
                setPadding(0, UiTheme.dp(this@MainActivity, 3f), 0, 0)
            }
            col.addView(iv)
            col.addView(tv)
            row.addView(col)
        }
        wrap.addView(row)
        navBar.addView(wrap)
    }

    private fun renderActiveTab() {
        contentHost.removeAllViews()
        when (activeTab) {
            Tab.EXPLORE -> renderExploreTab()
            Tab.CHARACTER -> renderCharacterTab()
            Tab.RECURRING -> renderRecurringTab()
            Tab.SETTINGS -> renderSettingsTab()
        }
    }

    // -------------------------------------------------------------------------
    // TAB 1: EXPLORE
    // -------------------------------------------------------------------------
    private fun renderExploreTab() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Header Card
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 12f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 10f)
            )
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(UiTheme.label(this, "OSRS MoneyMaker", 20f, palette.textPrimary, bold = true))
        exploreStatusTv = UiTheme.label(this, "", 11.5f, palette.textMuted, tabular = true)
        titleCol.addView(exploreStatusTv)
        titleRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Quick Price Mode cycle pill
        exploreModePill = UiTheme.chip(
            this,
            controller.settings.priceMode.shortLabel,
            palette.accentSoft,
            palette.accent,
            palette.accent,
            sizeSp = 11f,
            padH = 10f,
            padV = 6f
        ).apply {
            setOnClickListener {
                val modes = PriceMode.entries
                val next = modes[(modes.indexOf(controller.settings.priceMode) + 1) % modes.size]
                controller.updateSettings(controller.settings.copy(priceMode = next))
            }
        }
        titleRow.addView(exploreModePill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = UiTheme.dp(this@MainActivity, 4f)
        })

        exploreRefreshBtn = UiTheme.iconButton(this, palette, R.drawable.ic_refresh, palette.accent) {
            controller.refreshLivePrices()
        }
        titleRow.addView(exploreRefreshBtn)
        titleRow.addView(
            UiTheme.iconButton(this, palette, R.drawable.ic_filter, palette.textPrimary) {
                FilterDialog.show(this, palette, controller.filter) { next ->
                    controller.updateFilter(next)
                }
            }
        )
        header.addView(titleRow)

        // Search Box
        val searchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiTheme.roundedBg(this@MainActivity, palette.surfaceAlt, 12f, palette.stroke, 1f)
            setPadding(
                UiTheme.dp(this@MainActivity, 10f),
                UiTheme.dp(this@MainActivity, 2f),
                UiTheme.dp(this@MainActivity, 6f),
                UiTheme.dp(this@MainActivity, 2f)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiTheme.dp(this@MainActivity, 42f)
            ).apply {
                topMargin = UiTheme.dp(this@MainActivity, 10f)
            }
        }
        val searchIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(palette.textMuted)
            val sz = UiTheme.dp(this@MainActivity, 18f)
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                rightMargin = UiTheme.dp(this@MainActivity, 8f)
            }
        }
        val clearBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(palette.textMuted)
            val sz = UiTheme.dp(this@MainActivity, 28f)
            val p = UiTheme.dp(this@MainActivity, 6f)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            visibility = if (controller.filter.query.isNotEmpty()) View.VISIBLE else View.GONE
        }
        exploreSearchEt = EditText(this).apply {
            hint = "Search methods, bosses, skills, items..."
            setHintTextColor(palette.textMuted)
            setTextColor(palette.textPrimary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
            background = null
            isSingleLine = true
            setText(controller.filter.query)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val txt = s?.toString() ?: ""
                    clearBtn.visibility = if (txt.isNotEmpty()) View.VISIBLE else View.GONE
                    if (txt != controller.filter.query) {
                        controller.updateFilter(controller.filter.copy(query = txt))
                    }
                }
            })
        }
        clearBtn.setOnClickListener { exploreSearchEt?.setText("") }
        searchWrap.addView(searchIcon)
        searchWrap.addView(exploreSearchEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchWrap.addView(clearBtn)
        header.addView(searchWrap)

        // Quick Filter Chip Bar
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = UiTheme.dp(this@MainActivity, 9f)
            }
        }
        exploreChipBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipScroll.addView(exploreChipBar)
        header.addView(chipScroll)

        root.addView(header)
        root.addView(UiTheme.divider(this, palette))

        // Summary bar
        val sumRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 7f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 5f)
            )
        }
        exploreSummaryTv = UiTheme.label(this, "", 11.5f, palette.textMuted, tabular = true)
        sumRow.addView(exploreSummaryTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sumRow.addView(
            UiTheme.label(this, "Sort: ", 11.5f, palette.textMuted).apply {
                setOnClickListener {
                    FilterDialog.show(this@MainActivity, palette, controller.filter) { controller.updateFilter(it) }
                }
            }
        )
        sumRow.addView(
            UiTheme.label(this, controller.filter.sortMode.label, 11.5f, palette.accent, bold = true).apply {
                tag = "sort_label"
                setOnClickListener {
                    FilterDialog.show(this@MainActivity, palette, controller.filter) { controller.updateFilter(it) }
                }
            }
        )
        root.addView(sumRow)

        // List / Empty state
        val listHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        exploreAdapter = MethodListAdapter()
        exploreListView = ListView(this).apply {
            adapter = exploreAdapter
            divider = null
            dividerHeight = 0
            clipToPadding = false
            setPadding(
                UiTheme.dp(this@MainActivity, 12f),
                UiTheme.dp(this@MainActivity, 2f),
                UiTheme.dp(this@MainActivity, 12f),
                UiTheme.dp(this@MainActivity, 16f)
            )
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        }
        exploreEmptyTv = UiTheme.label(
            this,
            "No money-making methods match your filters.\nTap Reset in Filters or adjust your character levels.",
            13.5f,
            palette.textMuted
        ).apply {
            gravity = Gravity.CENTER
            setPadding(UiTheme.dp(this@MainActivity, 28f), 0, UiTheme.dp(this@MainActivity, 28f), 0)
            visibility = View.GONE
        }
        listHost.addView(exploreListView)
        listHost.addView(exploreEmptyTv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(listHost)

        contentHost.addView(root)
        updateExploreInPlace()
    }

    private fun updateExploreInPlace() {
        val f = controller.filter
        exploreStatusTv?.text = when {
            controller.isLoadingData -> "Loading OSRS Wiki dataset..."
            controller.isRefreshingPrices -> "Syncing live GE prices..."
            controller.pricesUpdatedAt > 0L ->
                "● Live prices ${Formatters.formatRelativeAge(controller.pricesUpdatedAt)} (${controller.latestPrices.size} items)"
            else -> "○ Offline wiki baseline prices"
        }
        exploreStatusTv?.setTextColor(
            when {
                controller.isRefreshingPrices -> palette.accent
                controller.pricesUpdatedAt > 0L -> palette.profit
                else -> palette.textMuted
            }
        )
        exploreModePill?.text = controller.settings.priceMode.shortLabel
        exploreRefreshBtn?.alpha = if (controller.isRefreshingPrices) 0.45f else 1f

        val total = controller.computedAll.size
        val shown = controller.filteredList.size
        exploreSummaryTv?.text = "Showing $shown of $total methods"
        contentHost.findViewWithTag<TextView>("sort_label")?.text = f.sortMode.label

        // Rebuild quick chips
        exploreChipBar?.let { bar ->
            bar.removeAllViews()
            fun addChip(lbl: String, active: Boolean, onClick: () -> Unit) {
                val p = UiTheme.filterPill(this, palette, lbl, active, onClick)
                bar.addView(
                    p,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = UiTheme.dp(this@MainActivity, 6f) }
                )
            }
            addChip("Smart Match", f.sortMode == SortMode.SMART) {
                controller.updateFilter(f.copy(sortMode = SortMode.SMART))
            }
            val onlyLow = f.allowedEfforts == setOf(EffortLevel.LOW)
            addChip("Low Effort", onlyLow) {
                val nextEf = if (onlyLow) {
                    setOf(EffortLevel.LOW, EffortLevel.MODERATE, EffortLevel.HIGH, EffortLevel.UNKNOWN)
                } else setOf(EffortLevel.LOW)
                controller.updateFilter(f.copy(allowedEfforts = nextEf))
            }
            addChip("Unlocked", f.levelMode == LevelFilterMode.UNLOCKED) {
                controller.updateFilter(
                    f.copy(levelMode = if (f.levelMode == LevelFilterMode.UNLOCKED) LevelFilterMode.ALL else LevelFilterMode.UNLOCKED)
                )
            }
            addChip("Almost (+5)", f.levelMode == LevelFilterMode.ALMOST) {
                controller.updateFilter(
                    f.copy(levelMode = if (f.levelMode == LevelFilterMode.ALMOST) LevelFilterMode.ALL else LevelFilterMode.ALMOST)
                )
            }
            addChip("F2P", f.f2pOnly) { controller.updateFilter(f.copy(f2pOnly = !f.f2pOnly)) }
            addChip("★ Favs", f.favoritesOnly) { controller.updateFilter(f.copy(favoritesOnly = !f.favoritesOnly)) }
            for (cat in listOf(
                MethodCategory.COMBAT, MethodCategory.SKILLING, MethodCategory.PROCESSING,
                MethodCategory.COLLECTING, MethodCategory.RECURRING
            )) {
                addChip(cat.label, f.category == cat) {
                    controller.updateFilter(
                        f.copy(category = if (f.category == cat) MethodCategory.ALL else cat)
                    )
                }
            }
        }

        exploreAdapter?.setItems(controller.filteredList)
        val isEmpty = !controller.isLoadingData && controller.filteredList.isEmpty()
        exploreEmptyTv?.visibility = if (isEmpty) View.VISIBLE else View.GONE
        exploreListView?.visibility = if (isEmpty) View.GONE else View.VISIBLE
    }

    private inner class MethodListAdapter : BaseAdapter() {
        private var items: List<ComputedMethod> = emptyList()

        fun setItems(list: List<ComputedMethod>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): ComputedMethod = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val c = items[position]
            val m = c.method
            val ctx = this@MainActivity

            val outer = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, UiTheme.dp(ctx, 8f))
            }
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = UiTheme.rippleBg(ctx, palette.surface, palette.ripple, 15f, palette.stroke, 1f)
                setPadding(UiTheme.dp(ctx, 13f), UiTheme.dp(ctx, 11f), UiTheme.dp(ctx, 13f), UiTheme.dp(ctx, 11f))
                setOnClickListener {
                    MethodDetailDialog.show(ctx, controller, palette, m.id)
                }
            }

            // Row 1: Title + Profit + Star
            val top = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }
            val titleCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            titleCol.addView(
                UiTheme.label(ctx, m.title, 14.5f, palette.textPrimary, bold = true, maxLines = 2)
            )
            val sub = buildString {
                append(m.category.label)
                if (m.kind == GuideKind.RECURRING) {
                    append(" • ")
                    append(Formatters.formatCooldownHours(m.recurrenceHours))
                } else if (c.totalXpPerHour > 0L) {
                    append(" • ")
                    append(Formatters.formatXp(c.totalXpPerHour))
                }
                if (c.hasCustomKph) append(" • Custom rate")
            }
            titleCol.addView(
                UiTheme.label(ctx, sub, 11f, palette.textMuted, tabular = true, maxLines = 1).apply {
                    setPadding(0, UiTheme.dp(ctx, 3f), 0, 0)
                }
            )
            top.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = UiTheme.dp(ctx, 8f)
            })

            val profitCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            val displayProfit = if (m.kind == GuideKind.RECURRING) c.effectiveProfitPerHour else c.netProfitPerHour
            val profitColor = when {
                displayProfit > 0L -> palette.profit
                displayProfit < 0L -> palette.loss
                else -> palette.textSecondary
            }
            profitCol.addView(
                UiTheme.label(
                    ctx,
                    Formatters.formatGp(displayProfit, showPlus = displayProfit > 0, suffix = "/hr"),
                    15f,
                    profitColor,
                    bold = true,
                    tabular = true,
                    maxLines = 1
                )
            )
            if (m.kind == GuideKind.RECURRING) {
                profitCol.addView(
                    UiTheme.label(ctx, "${Formatters.formatGp(c.netProfitPerRun)}/run", 10.5f, palette.textSecondary, tabular = true)
                )
            } else if (kotlin.math.abs(c.profitDeltaVsWiki) >= 10_000L) {
                val dc = if (c.profitDeltaVsWiki > 0L) palette.profit else palette.loss
                profitCol.addView(
                    UiTheme.label(ctx, Formatters.formatGp(c.profitDeltaVsWiki, showPlus = true), 10.5f, dc, tabular = true)
                )
            }
            top.addView(profitCol)

            val isFav = controller.favorites.contains(m.id)
            val star = ImageView(ctx).apply {
                setImageResource(if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
                setColorFilter(if (isFav) palette.accent else palette.textMuted)
                val sz = UiTheme.dp(ctx, 28f)
                val pd = UiTheme.dp(ctx, 5f)
                setPadding(pd, 0, 0, pd)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { leftMargin = UiTheme.dp(ctx, 4f) }
                setOnClickListener { controller.toggleFavorite(m.id) }
            }
            top.addView(star)
            card.addView(top)

            // Row 2: Badges (Members/F2P, Effort, Skill status, Smart insight)
            val badges = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiTheme.dp(ctx, 8f) }
            }
            fun addBadge(txt: String, bg: Int, fg: Int) {
                badges.addView(
                    UiTheme.chip(ctx, txt, bg, fg, sizeSp = 10f, padH = 7f, padV = 3f),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = UiTheme.dp(ctx, 5f) }
                )
            }
            if (m.members) addBadge("P2P", palette.p2pSoft, palette.p2p)
            else addBadge("F2P", palette.f2pSoft, palette.f2p)

            val efColor = when (m.effort) {
                EffortLevel.LOW -> palette.profit
                EffortLevel.MODERATE -> palette.warning
                EffortLevel.HIGH -> palette.loss
                EffortLevel.UNKNOWN -> palette.textSecondary
            }
            addBadge(m.effort.shortLabel, UiTheme.withAlpha(efColor, 0x22), efColor)

            if (m.risky) addBadge("RISKY", palette.lossSoft, palette.loss)
            if (m.obsolete) addBadge("OBSOLETE", palette.surfaceAlt, palette.textMuted)

            val unlockColor = when (c.unlockStatus) {
                UnlockStatus.UNLOCKED -> palette.profit
                UnlockStatus.REC_MISSING -> palette.f2p
                UnlockStatus.ALMOST_THERE -> palette.warning
                UnlockStatus.LOCKED -> palette.loss
            }
            val unlockText = when {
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
            addBadge(unlockText, UiTheme.withAlpha(unlockColor, 0x20), unlockColor)

            val reqQuestCount = RequirementClassifier.countRequiredQuests(m.quests)
            if (reqQuestCount > 0) {
                val qLabel = if (reqQuestCount == 1) "QUEST" else "$reqQuestCount Q"
                addBadge(qLabel, palette.warningSoft, palette.warning)
            }

            val insight = MethodFilterEngine.buildInsightBadge(c)
            if (insight.isNotEmpty() && !insight.contains("away") && insight != "Obsolete guide") {
                addBadge(insight, palette.accentSoft, palette.accent)
            }
            card.addView(badges)

            outer.addView(card)
            return outer
        }
    }

    // -------------------------------------------------------------------------
    // TAB 2: CHARACTER (RSN Hiscores + 24 Skills + Effort Profile)
    // -------------------------------------------------------------------------
    private fun renderCharacterTab() {
        contentHost.removeAllViews()
        val p = controller.profile
        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 20f)
            )
        }

        body.addView(UiTheme.label(this, "My Character", 22f, palette.textPrimary, bold = true))
        body.addView(
            UiTheme.label(
                this,
                "Import your live OSRS Hiscores or tap any skill to filter methods accurately.",
                12.5f,
                palette.textSecondary
            ).apply { setPadding(0, UiTheme.dp(this@MainActivity, 2f), 0, UiTheme.dp(this@MainActivity, 12f)) }
        )

        // Hero stats + unlock progress
        val activePool = controller.computedAll.filter { !it.method.obsolete }
        val unlockedCount = activePool.count {
            it.unlockStatus == UnlockStatus.UNLOCKED || it.unlockStatus == UnlockStatus.REC_MISSING
        }
        val frac = if (activePool.isNotEmpty()) unlockedCount.toFloat() / activePool.size else 0f

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedBg(this@MainActivity, palette.surface, 16f, palette.stroke, 1f)
            setPadding(UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f))
        }
        val statRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun addHeroStat(lbl: String, value: String, color: Int) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(UiTheme.label(this, lbl, 10.5f, palette.textMuted, bold = true))
            col.addView(UiTheme.label(this, value, 19f, color, bold = true, tabular = true))
            statRow.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        addHeroStat("TOTAL LEVEL", "${p.totalLevel}", palette.accent)
        addHeroStat("COMBAT", "${p.combatLevel}", palette.textPrimary)
        addHeroStat("UNLOCKED", "$unlockedCount/${activePool.size}", palette.profit)
        hero.addView(statRow)

        val progress = ProgressPillBar(this).apply {
            setState(frac, palette.profit, palette.surfaceAlt)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this@MainActivity, 8f)).apply {
                topMargin = UiTheme.dp(this@MainActivity, 10f)
            }
        }
        hero.addView(progress)
        body.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = UiTheme.dp(this@MainActivity, 10f)
        })

        // Hiscores RSN lookup card
        val hsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedBg(this@MainActivity, palette.surface, 16f, palette.stroke, 1f)
            setPadding(UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f))
        }
        hsCard.addView(UiTheme.label(this, "IMPORT FROM OSRS HISCORES", 11f, palette.textMuted, bold = true))
        val hsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiTheme.dp(this@MainActivity, 8f)
            }
        }
        val rsnEt = EditText(this).apply {
            hint = "Enter RuneScape Name (RSN)"
            setText(p.rsn)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textMuted)
            isSingleLine = true
            background = UiTheme.roundedBg(this@MainActivity, palette.surfaceAlt, 10f, palette.stroke, 1f)
            setPadding(UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 10f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 10f))
        }
        hsRow.addView(rsnEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = UiTheme.dp(this@MainActivity, 8f)
        })
        hsRow.addView(
            UiTheme.primaryButton(this, palette, if (controller.isLookingUpPlayer) "..." else "Fetch") {
                val rsn = rsnEt.text.toString().trim()
                if (rsn.isNotEmpty()) {
                    controller.lookupHiscores(rsn) { }
                } else {
                    Toast.makeText(this, "Enter an RSN first", Toast.LENGTH_SHORT).show()
                }
            }
        )
        hsCard.addView(hsRow)

        // Presets
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiTheme.dp(this@MainActivity, 9f)
            }
        }
        listOf(1 to "Fresh", 50 to "Mid 50s", 75 to "Late 75s", 99 to "Max 99s").forEachIndexed { i, (lvl, lbl) ->
            presetRow.addView(
                UiTheme.filterPill(this, palette, lbl, false) { controller.applyLevelPreset(lvl) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < 3) rightMargin = UiTheme.dp(this@MainActivity, 6f)
                }
            )
        }
        hsCard.addView(presetRow)
        body.addView(hsCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = UiTheme.dp(this@MainActivity, 10f)
        })

        // Preferences card (comfort effort + member + strict rec)
        val prefCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.roundedBg(this@MainActivity, palette.surface, 16f, palette.stroke, 1f)
            setPadding(UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f))
        }
        prefCard.addView(UiTheme.label(this, "PREFERRED EFFORT LEVEL (SMART MATCH)", 11f, palette.textMuted, bold = true))
        val efRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiTheme.dp(this@MainActivity, 8f)
                bottomMargin = UiTheme.dp(this@MainActivity, 8f)
            }
        }
        listOf(EffortLevel.LOW, EffortLevel.MODERATE, EffortLevel.HIGH).forEachIndexed { i, ef ->
            efRow.addView(
                UiTheme.filterPill(this, palette, ef.label, p.comfortEffort == ef) {
                    controller.updateProfile(p.copy(comfortEffort = ef))
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < 2) rightMargin = UiTheme.dp(this@MainActivity, 6f)
                }
            )
        }
        prefCard.addView(efRow)

        fun addPrefSwitch(lbl: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, UiTheme.dp(this@MainActivity, 4f), 0, UiTheme.dp(this@MainActivity, 4f))
            }
            r.addView(UiTheme.label(this, lbl, 13f, palette.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(Switch(this).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            })
            prefCard.addView(r)
        }
        addPrefSwitch("I have Membership (include P2P)", p.isMember) {
            controller.updateProfile(p.copy(isMember = it))
        }
        addPrefSwitch("Require recommended skill levels", p.requireRecommended) {
            controller.updateProfile(p.copy(requireRecommended = it))
        }
        body.addView(prefCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = UiTheme.dp(this@MainActivity, 12f)
        })

        // 24 Skills Grid (3 columns)
        body.addView(
            UiTheme.label(this, "SKILLS (TAP TO ADJUST LEVEL)", 11f, palette.textMuted, bold = true).apply {
                setPadding(UiTheme.dp(this@MainActivity, 2f), 0, 0, UiTheme.dp(this@MainActivity, 8f))
            }
        )
        var row: LinearLayout? = null
        Skill.entries.forEachIndexed { idx, sk ->
            if (idx % 3 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = UiTheme.dp(this@MainActivity, 7f) }
                }
                body.addView(row)
            }
            val lvl = p.levelOf(sk)
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiTheme.rippleBg(this@MainActivity, palette.surface, palette.ripple, 12f, palette.stroke, 1f)
                setPadding(UiTheme.dp(this@MainActivity, 8f), UiTheme.dp(this@MainActivity, 9f), UiTheme.dp(this@MainActivity, 8f), UiTheme.dp(this@MainActivity, 9f))
                setOnClickListener { showSkillPickerDialog(sk, lvl) }
            }
            val emb = SkillEmblemView(this).apply {
                configure(sk.shortName, sk.colorHex)
                val sz = UiTheme.dp(this@MainActivity, 28f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(this@MainActivity, 7f) }
            }
            val txtCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            txtCol.addView(UiTheme.label(this, sk.shortName, 10.5f, palette.textMuted, bold = true))
            txtCol.addView(
                UiTheme.label(
                    this,
                    "$lvl",
                    15.5f,
                    if (lvl >= 99) palette.accent else palette.textPrimary,
                    bold = true,
                    tabular = true
                )
            )
            cell.addView(emb)
            cell.addView(txtCol)
            row?.addView(
                cell,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx % 3 < 2) rightMargin = UiTheme.dp(this@MainActivity, 7f)
                }
            )
        }

        scroll.addView(body)
        contentHost.addView(scroll)
    }

    private fun showSkillPickerDialog(skill: Skill, current: Int) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiTheme.dp(this@MainActivity, 22f), UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 22f), UiTheme.dp(this@MainActivity, 8f))
        }
        val numTv = UiTheme.label(this, "Level $current", 24f, palette.accent, bold = true, tabular = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, UiTheme.dp(this@MainActivity, 10f))
        }
        var selectedLvl = current
        val seek = SeekBar(this).apply {
            max = 98
            progress = (current - 1).coerceIn(0, 98)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    selectedLvl = p + 1
                    numTv.text = "Level $selectedLvl"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiTheme.dp(this@MainActivity, 12f)
            }
        }
        listOf(1, 50, 70, 85, 99).forEachIndexed { idx, preset ->
            quickRow.addView(
                UiTheme.filterPill(this, palette, "$preset", false) {
                    selectedLvl = preset
                    seek.progress = preset - 1
                    numTv.text = "Level $preset"
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < 4) rightMargin = UiTheme.dp(this@MainActivity, 4f)
                }
            )
        }
        wrap.addView(numTv)
        wrap.addView(seek)
        wrap.addView(quickRow)

        AlertDialog.Builder(this)
            .setTitle(skill.displayName)
            .setView(wrap)
            .setPositiveButton("Save") { _, _ -> controller.setSkillLevel(skill, selectedLvl) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // -------------------------------------------------------------------------
    // TAB 3: RECURRING RUNS PLANNER
    // -------------------------------------------------------------------------
    private fun renderRecurringTab() {
        contentHost.removeAllViews()
        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        recurringContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 20f)
            )
        }
        scroll.addView(recurringContainer)
        contentHost.addView(scroll)
        populateRecurringTab()
    }

    private fun populateRecurringTab() {
        val box = recurringContainer ?: return
        box.removeAllViews()

        box.addView(UiTheme.label(this, "Recurring Runs", 22f, palette.textPrimary, bold = true))
        box.addView(
            UiTheme.label(
                this,
                "Track birdhouses, herb runs, battlestaves & daily money makers with live cooldowns.",
                12.5f,
                palette.textSecondary
            ).apply { setPadding(0, UiTheme.dp(this@MainActivity, 2f), 0, UiTheme.dp(this@MainActivity, 12f)) }
        )

        val now = System.currentTimeMillis()
        val recurring = controller.computedAll
            .filter { it.method.kind == GuideKind.RECURRING && !it.method.obsolete }
            .sortedByDescending { c ->
                val done = controller.recurringDoneAt[c.method.id] ?: 0L
                val cd = (c.method.recurrenceHours * 3_600_000.0).toLong()
                val ready = done == 0L || cd == 0L || now >= done + cd
                if (ready) c.netProfitPerRun + 1_000_000_000L else c.netProfitPerRun
            }

        for (c in recurring) {
            val m = c.method
            val lastDone = controller.recurringDoneAt[m.id] ?: 0L
            val cdMillis = (m.recurrenceHours * 3_600_000.0).toLong()
            val remaining = if (lastDone > 0L && cdMillis > 0L) (lastDone + cdMillis) - now else 0L
            val isReady = remaining <= 0L

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = UiTheme.rippleBg(this@MainActivity, palette.surface, palette.ripple, 15f, palette.stroke, 1f)
                setPadding(UiTheme.dp(this@MainActivity, 13f), UiTheme.dp(this@MainActivity, 11f), UiTheme.dp(this@MainActivity, 13f), UiTheme.dp(this@MainActivity, 11f))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = UiTheme.dp(this@MainActivity, 9f)
                }
                setOnClickListener { MethodDetailDialog.show(this@MainActivity, controller, palette, m.id) }
            }

            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(UiTheme.label(this, m.title, 14f, palette.textPrimary, bold = true, maxLines = 2))
            left.addView(
                UiTheme.label(
                    this,
                    "${Formatters.formatGp(c.netProfitPerRun)}/run • ${Formatters.formatGp(c.effectiveProfitPerHour)} eff/hr • ${Formatters.formatDurationMinutes(m.activityMinutes)}",
                    11f,
                    palette.profit,
                    tabular = true
                ).apply { setPadding(0, UiTheme.dp(this@MainActivity, 3f), 0, 0) }
            )
            top.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = UiTheme.dp(this@MainActivity, 8f)
            })

            val actionBtn = if (isReady) {
                UiTheme.primaryButton(this, palette, "Done") {
                    controller.markRecurringDone(m.id)
                }
            } else {
                UiTheme.secondaryButton(this, palette, "Reset") {
                    controller.clearRecurringDone(m.id)
                }
            }
            top.addView(actionBtn)
            card.addView(top)

            // Consistent requirement badges row on Recurring cards
            val reqBadges = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiTheme.dp(this@MainActivity, 7f) }
            }
            fun addRecBadge(txt: String, bg: Int, fg: Int) {
                reqBadges.addView(
                    UiTheme.chip(this, txt, bg, fg, sizeSp = 10f, padH = 7f, padV = 3f),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = UiTheme.dp(this@MainActivity, 5f) }
                )
            }
            val rUnlockColor = when (c.unlockStatus) {
                UnlockStatus.UNLOCKED -> palette.profit
                UnlockStatus.REC_MISSING -> palette.f2p
                UnlockStatus.ALMOST_THERE -> palette.warning
                UnlockStatus.LOCKED -> palette.loss
            }
            val rUnlockText = when {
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
            addRecBadge(if (m.members) "P2P" else "F2P", if (m.members) palette.p2pSoft else palette.f2pSoft, if (m.members) palette.p2p else palette.f2p)
            addRecBadge(rUnlockText, UiTheme.withAlpha(rUnlockColor, 0x20), rUnlockColor)
            val rQuestCnt = RequirementClassifier.countRequiredQuests(m.quests)
            if (rQuestCnt > 0) {
                addRecBadge(if (rQuestCnt == 1) "QUEST" else "$rQuestCnt Q", palette.warningSoft, palette.warning)
            }
            card.addView(reqBadges)

            if (cdMillis > 0L) {
                val frac = if (isReady) 1f else (1f - remaining.toFloat() / cdMillis.toFloat()).coerceIn(0f, 1f)
                val bar = ProgressPillBar(this).apply {
                    setState(frac, if (isReady) palette.profit else palette.warning, palette.surfaceAlt)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this@MainActivity, 6f)).apply {
                        topMargin = UiTheme.dp(this@MainActivity, 9f)
                    }
                }
                card.addView(bar)
                card.addView(
                    UiTheme.label(
                        this,
                        "${Formatters.formatCooldownHours(m.recurrenceHours)} • ${if (isReady) "Ready to run!" else Formatters.formatCountdownMillis(remaining)}",
                        11f,
                        if (isReady) palette.profit else palette.warning,
                        bold = true,
                        tabular = true
                    ).apply { setPadding(0, UiTheme.dp(this@MainActivity, 5f), 0, 0) }
                )
            }
            box.addView(card)
        }
    }

    // -------------------------------------------------------------------------
    // TAB 4: SETTINGS & INSIGHTS
    // -------------------------------------------------------------------------
    private fun renderSettingsTab() {
        contentHost.removeAllViews()
        val s = controller.settings
        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 14f),
                UiTheme.dp(this@MainActivity, 22f)
            )
        }

        body.addView(UiTheme.label(this, "Insights & Settings", 22f, palette.textPrimary, bold = true))
        body.addView(
            UiTheme.label(this, "Dynamic pricing rules, appearance, and account highlights.", 12.5f, palette.textSecondary)
                .apply { setPadding(0, UiTheme.dp(this@MainActivity, 2f), 0, UiTheme.dp(this@MainActivity, 12f)) }
        )

        fun card(title: String): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = UiTheme.roundedBg(this@MainActivity, palette.surface, 16f, palette.stroke, 1f)
                setPadding(UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 12f))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = UiTheme.dp(this@MainActivity, 10f)
                }
                addView(UiTheme.label(this@MainActivity, title, 11f, palette.textMuted, bold = true).apply {
                    setPadding(0, 0, 0, UiTheme.dp(this@MainActivity, 8f))
                })
            }
        }

        // Highlights for your character
        val activeUnlocked = controller.computedAll.filter {
            !it.method.obsolete &&
                (it.unlockStatus == UnlockStatus.UNLOCKED || it.unlockStatus == UnlockStatus.REC_MISSING) &&
                (controller.profile.isMember || !it.method.members)
        }
        val bestOverall = activeUnlocked.maxByOrNull { it.netProfitPerHour }
        val bestAfk = activeUnlocked.filter { it.method.effort == EffortLevel.LOW }.maxByOrNull { it.netProfitPerHour }
        val bestRec = activeUnlocked.filter { it.method.kind == GuideKind.RECURRING }.maxByOrNull { it.netProfitPerRun }

        val insightsCard = card("TOP PICKS FOR YOUR CHARACTER")
        fun addInsightRow(tag: String, c: ComputedMethod?, suffix: String = "/hr") {
            if (c == null) return
            val valNum = if (c.method.kind == GuideKind.RECURRING) c.netProfitPerRun else c.netProfitPerHour
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiTheme.rippleBg(this@MainActivity, palette.surfaceAlt, palette.ripple, 10f)
                setPadding(UiTheme.dp(this@MainActivity, 10f), UiTheme.dp(this@MainActivity, 9f), UiTheme.dp(this@MainActivity, 10f), UiTheme.dp(this@MainActivity, 9f))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = UiTheme.dp(this@MainActivity, 6f)
                }
                setOnClickListener { MethodDetailDialog.show(this@MainActivity, controller, palette, c.method.id) }
            }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(UiTheme.label(this, tag, 10f, palette.accent, bold = true))
            left.addView(UiTheme.label(this, c.method.title, 13f, palette.textPrimary, bold = true, maxLines = 1))
            row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(UiTheme.label(this, Formatters.formatGp(valNum, suffix = suffix), 13.5f, palette.profit, bold = true, tabular = true))
            insightsCard.addView(row)
        }
        addInsightRow("BEST OVERALL", bestOverall)
        addInsightRow("BEST LOW-EFFORT / AFK", bestAfk)
        addInsightRow("BEST RECURRING RUN", bestRec, "/run")
        if (bestOverall == null) {
            insightsCard.addView(UiTheme.label(this, "No unlocked methods yet. Set your levels in the Character tab!", 12.5f, palette.textSecondary))
        }
        body.addView(insightsCard)

        // Pricing engine card
        val priceCard = card("DYNAMIC GRAND EXCHANGE PRICING")
        val pmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiTheme.dp(this@MainActivity, 6f)
            }
        }
        PriceMode.entries.forEachIndexed { idx, mode ->
            pmRow.addView(
                UiTheme.filterPill(this, palette, mode.shortLabel, s.priceMode == mode) {
                    controller.updateSettings(s.copy(priceMode = mode))
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < PriceMode.entries.size - 1) rightMargin = UiTheme.dp(this@MainActivity, 5f)
                }
            )
        }
        priceCard.addView(pmRow)
        priceCard.addView(
            UiTheme.label(this, s.priceMode.description, 11.5f, palette.textSecondary).apply {
                setPadding(0, 0, 0, UiTheme.dp(this@MainActivity, 8f))
            }
        )
        val taxRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiTheme.dp(this@MainActivity, 4f), 0, UiTheme.dp(this@MainActivity, 8f))
        }
        taxRow.addView(UiTheme.label(this, "Deduct 2% GE Tax (cap 5m)", 13.5f, palette.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        taxRow.addView(Switch(this).apply {
            isChecked = s.applyGeTax
            setOnCheckedChangeListener { _, isChecked ->
                controller.updateSettings(s.copy(applyGeTax = isChecked))
            }
        })
        priceCard.addView(taxRow)
        priceCard.addView(
            UiTheme.primaryButton(this, palette, if (controller.isRefreshingPrices) "Syncing..." else "Refresh Live GE Prices Now") {
                controller.refreshLivePrices()
            }
        )
        body.addView(priceCard)

        // Appearance card
        val themeCard = card("APPEARANCE")
        val tmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiTheme.dp(this@MainActivity, 8f)
            }
        }
        ThemeMode.entries.forEachIndexed { idx, mode ->
            tmRow.addView(
                UiTheme.filterPill(this, palette, mode.label, s.themeMode == mode) {
                    controller.updateSettings(s.copy(themeMode = mode))
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < ThemeMode.entries.size - 1) rightMargin = UiTheme.dp(this@MainActivity, 5f)
                }
            )
        }
        themeCard.addView(tmRow)

        val acRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        AccentPalette.entries.forEachIndexed { idx, ac ->
            acRow.addView(
                UiTheme.filterPill(this, palette, ac.label, s.accent == ac) {
                    controller.updateSettings(s.copy(accent = ac))
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < AccentPalette.entries.size - 1) rightMargin = UiTheme.dp(this@MainActivity, 5f)
                }
            )
        }
        themeCard.addView(acRow)
        body.addView(themeCard)

        // Data management card
        val dataCard = card("DATA & OVERRIDES")
        dataCard.addView(
            UiTheme.label(
                this,
                "Dataset: ${controller.methods.size} guides scraped from OSRS Wiki\nCustom rates: ${controller.customKph.size} • Favorites: ${controller.favorites.size}",
                12f,
                palette.textSecondary,
                tabular = true
            ).apply { setPadding(0, 0, 0, UiTheme.dp(this@MainActivity, 10f)) }
        )
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            UiTheme.secondaryButton(this, palette, "Reset KPHs") {
                controller.resetCustomKphs()
                Toast.makeText(this, "Reset custom rates", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = UiTheme.dp(this@MainActivity, 8f)
            }
        )
        btnRow.addView(
            UiTheme.secondaryButton(this, palette, "Clear Favs") {
                controller.clearFavorites()
                Toast.makeText(this, "Cleared favorites", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        dataCard.addView(btnRow)
        body.addView(dataCard)

        // Attribution
        body.addView(
            UiTheme.label(
                this,
                "Guide data sourced from the Old School RuneScape Wiki (CC BY-NC-SA 3.0). Live prices via prices.runescape.wiki real-time API. Character lookup via official Jagex OSRS Hiscores.",
                11f,
                palette.textMuted
            ).apply {
                gravity = Gravity.CENTER
                setPadding(UiTheme.dp(this@MainActivity, 8f), UiTheme.dp(this@MainActivity, 6f), UiTheme.dp(this@MainActivity, 8f), 0)
            }
        )

        scroll.addView(body)
        contentHost.addView(scroll)
    }
}

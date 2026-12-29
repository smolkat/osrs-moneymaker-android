package com.smolkat.osrsmoneymaker

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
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
import com.smolkat.osrsmoneymaker.core.DiaryTier
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.LevelFilterMode
import com.smolkat.osrsmoneymaker.core.MethodCategory
import com.smolkat.osrsmoneymaker.core.MethodFilterEngine
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.PriceMode
import com.smolkat.osrsmoneymaker.core.RequirementClassifier
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.SortMode
import com.smolkat.osrsmoneymaker.core.ThemeMode
import com.smolkat.osrsmoneymaker.core.UnlockStatus
import com.smolkat.osrsmoneymaker.data.AppController
import com.smolkat.osrsmoneymaker.ui.BonderDialogs
import com.smolkat.osrsmoneymaker.ui.BonderTabView
import com.smolkat.osrsmoneymaker.ui.FilterDialog
import com.smolkat.osrsmoneymaker.ui.MarketTabView
import com.smolkat.osrsmoneymaker.ui.MethodDetailDialog
import com.smolkat.osrsmoneymaker.ui.Palette
import com.smolkat.osrsmoneymaker.ui.ProgressPillBar
import com.smolkat.osrsmoneymaker.ui.RecurringTabView
import com.smolkat.osrsmoneymaker.ui.SkillEmblemView
import com.smolkat.osrsmoneymaker.ui.UiTheme

class MainActivity : Activity() {
    private enum class Tab(val label: String, val iconRes: Int) {
        EXPLORE("Explore", R.drawable.ic_explore),
        BONDER("Bonder", R.drawable.ic_tab_bonder),
        RECURRING("Recurring", R.drawable.ic_recurring),
        MARKET("Market", R.drawable.ic_tab_market),
        PROFILE("Profile", R.drawable.ic_character)
    }

    private lateinit var controller: AppController
    private lateinit var palette: Palette
    private lateinit var rootFrame: FrameLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var navBar: LinearLayout

    private lateinit var bonderTab: BonderTabView
    private lateinit var recurringTab: RecurringTabView
    private lateinit var marketTab: MarketTabView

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

    // Scroll views preserved cleanly per non-list tab
    private val tickHandler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            when (activeTab) {
                Tab.BONDER -> bonderTab.tickSessionUi()
                Tab.RECURRING -> recurringTab.tickCooldowns()
                Tab.MARKET -> marketTab.tickLimits()
                else -> Unit
            }
            tickHandler.postDelayed(this, 1000L)
        }
    }

    private val stateListener: () -> Unit = { onStateChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        controller = AppController(this)
        palette = UiTheme.resolve(this, controller.settings.themeMode, controller.settings.accent)
        lastThemeSignature = "${controller.settings.themeMode}|${controller.settings.accent}"

        bonderTab = BonderTabView(
            this,
            controller,
            onSwitchToRecurring = { switchTab(Tab.RECURRING) },
            onSwitchToMarket = { switchTab(Tab.MARKET) }
        )
        recurringTab = RecurringTabView(this, controller) { renderActiveTab() }
        marketTab = MarketTabView(this, controller) { renderActiveTab() }

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(palette.bg)
            isFocusable = true
            isFocusableInTouchMode = true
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
        requestNotificationsIfNeeded()

        controller.addListener(stateListener)
        controller.initialize()
    }

    override fun onResume() {
        super.onResume()
        tickHandler.removeCallbacks(tickRunnable)
        tickHandler.post(tickRunnable)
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

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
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
            Tab.BONDER -> renderScrollableTab(bonderTab.build(palette))
            Tab.RECURRING -> renderScrollableTab(recurringTab.build(palette))
            Tab.MARKET -> renderScrollableTab(marketTab.build(palette))
            Tab.PROFILE -> renderProfileTab()
        }
    }

    private fun switchTab(tab: Tab) {
        if (activeTab == tab) return
        activeTab = tab
        tickHandler.removeCallbacks(tickRunnable)
        rebuildNavBar()
        renderActiveTab()
        if (tab in listOf(Tab.BONDER, Tab.RECURRING, Tab.MARKET)) {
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
                    if (selected) palette.accentSoft else Color.TRANSPARENT,
                    palette.ripple,
                    12f
                )
                setOnClickListener { switchTab(tab) }
            }
            val iconTint = if (selected) palette.accent else palette.textMuted
            val iv = ImageView(this).apply {
                setImageResource(tab.iconRes)
                setColorFilter(iconTint)
                val sz = UiTheme.dp(this@MainActivity, 20f)
                layoutParams = LinearLayout.LayoutParams(sz, sz)
            }
            val tv = UiTheme.label(
                this, tab.label, 10f, iconTint, bold = selected, maxLines = 1
            ).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding(0, UiTheme.dp(this@MainActivity, 3f), 0, 0)
            }
            col.addView(iv)
            col.addView(tv)
            row.addView(col)
        }
        wrap.addView(row)
        navBar.addView(wrap)
    }

    private fun renderScrollableTab(child: View) {
        contentHost.removeAllViews()
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(child)
        }
        contentHost.addView(scroll)
    }

    private fun renderActiveTab() {
        when (activeTab) {
            Tab.EXPLORE -> {
                contentHost.removeAllViews()
                renderExploreTab()
            }
            Tab.BONDER -> renderScrollableTab(bonderTab.build(palette))
            Tab.RECURRING -> renderScrollableTab(recurringTab.build(palette))
            Tab.MARKET -> renderScrollableTab(marketTab.build(palette))
            Tab.PROFILE -> renderProfileTab()
        }
    }

    // -------------------------------------------------------------------------
    // TAB 1: EXPLORE (659 OSRS Wiki Guides + Category Icons + Bond Timer Link)
    // -------------------------------------------------------------------------
    private fun renderExploreTab() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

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
        titleRow.addView(
            UiTheme.iconBadge(this, R.drawable.ic_coin, palette.accent, palette.accentSoft, 34f, 19f, 10f)
        )
        titleRow.addView(UiTheme.hSpace(this, 10f))
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(UiTheme.label(this, "OSRS MoneyMaker", 19.5f, palette.textPrimary, bold = true))
        exploreStatusTv = UiTheme.label(this, "", 11f, palette.textMuted, tabular = true)
        titleCol.addView(exploreStatusTv)
        titleRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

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
        titleRow.addView(
            exploreModePill,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = UiTheme.dp(this@MainActivity, 4f)
            }
        )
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

        val searchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiTheme.roundedBg(this@MainActivity, palette.surfaceAlt, 12f, palette.stroke, 1f)
            setPadding(
                UiTheme.dp(this@MainActivity, 10f), UiTheme.dp(this@MainActivity, 2f),
                UiTheme.dp(this@MainActivity, 6f), UiTheme.dp(this@MainActivity, 2f)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this@MainActivity, 42f)
            ).apply { topMargin = UiTheme.dp(this@MainActivity, 10f) }
        }
        searchWrap.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(palette.textMuted)
                val sz = UiTheme.dp(this@MainActivity, 18f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(this@MainActivity, 8f) }
            }
        )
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
            hint = "Search methods, bosses, Blast Furnace, items..."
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
        searchWrap.addView(exploreSearchEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchWrap.addView(clearBtn)
        header.addView(searchWrap)

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiTheme.dp(this@MainActivity, 9f) }
        }
        exploreChipBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipScroll.addView(exploreChipBar)
        header.addView(chipScroll)

        root.addView(header)
        root.addView(UiTheme.divider(this, palette))

        val sumRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 7f),
                UiTheme.dp(this@MainActivity, 14f), UiTheme.dp(this@MainActivity, 5f)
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
                UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 2f),
                UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 16f)
            )
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        }
        exploreEmptyTv = UiTheme.label(
            this,
            "No money-making methods match your filters.\nTap Reset in Filters or adjust your character levels.",
            13.5f, palette.textMuted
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
        val bondMid = controller.bondAnalysis().midPrice
        exploreStatusTv?.text = when {
            controller.isLoadingData -> "Loading OSRS Wiki dataset..."
            controller.isRefreshingPrices -> "Syncing live GE prices..."
            controller.pricesUpdatedAt > 0L ->
                "● ${Formatters.formatRelativeAge(controller.pricesUpdatedAt)} · Bond ${Formatters.formatGp(bondMid)}"
            else -> "○ Offline baseline · Bond ${Formatters.formatGp(bondMid)}"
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

        exploreChipBar?.let { bar ->
            bar.removeAllViews()
            fun addChip(lbl: String, active: Boolean, onClick: () -> Unit) {
                val p = UiTheme.filterPill(this, palette, lbl, active, onClick)
                bar.addView(
                    p,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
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
                setPadding(UiTheme.dp(ctx, 12f), UiTheme.dp(ctx, 11f), UiTheme.dp(ctx, 12f), UiTheme.dp(ctx, 11f))
                setOnClickListener { MethodDetailDialog.show(ctx, controller, palette, m.id) }
            }

            val top = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val catColor = UiTheme.categoryColor(m.category, palette)
            top.addView(
                UiTheme.iconBadge(
                    ctx,
                    UiTheme.categoryIconRes(m.category),
                    catColor,
                    UiTheme.withAlpha(catColor, 0x20),
                    boxDp = 34f,
                    iconDp = 18f,
                    radiusDp = 10f
                )
            )
            top.addView(UiTheme.hSpace(ctx, 10f))

            val titleCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            titleCol.addView(UiTheme.label(ctx, m.title, 14f, palette.textPrimary, bold = true, maxLines = 2))
            val sub = buildString {
                append(m.category.label)
                if (m.kind == GuideKind.RECURRING) {
                    append(" • ")
                    append(Formatters.formatCooldownHours(m.recurrenceHours))
                } else {
                    append(" • ")
                    append(Formatters.formatGp((c.netProfitPerHour / 60L), suffix = "/m"))
                    if (c.totalXpPerHour > 0L) {
                        append(" • ")
                        append(Formatters.formatGp(c.totalXpPerHour, suffix = " xp/h"))
                    }
                }
                if (c.hasCustomKph) append(" • Custom")
            }
            titleCol.addView(
                UiTheme.label(ctx, sub, 10.5f, palette.textMuted, tabular = true, maxLines = 1).apply {
                    setPadding(0, UiTheme.dp(ctx, 3f), 0, 0)
                }
            )
            top.addView(
                titleCol,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = UiTheme.dp(ctx, 8f)
                }
            )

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
                    14.5f, profitColor, bold = true, tabular = true, maxLines = 1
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
            top.addView(
                ImageView(ctx).apply {
                    setImageResource(if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
                    setColorFilter(if (isFav) palette.accent else palette.textMuted)
                    val sz = UiTheme.dp(ctx, 26f)
                    val pd = UiTheme.dp(ctx, 4f)
                    setPadding(pd, 0, 0, pd)
                    layoutParams = LinearLayout.LayoutParams(sz, sz).apply { leftMargin = UiTheme.dp(ctx, 4f) }
                    setOnClickListener { controller.toggleFavorite(m.id) }
                }
            )
            card.addView(top)

            val badges = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiTheme.dp(ctx, 8f) }
            }
            fun addBadge(txt: String, bg: Int, fg: Int) {
                badges.addView(
                    UiTheme.chip(ctx, txt, bg, fg, sizeSp = 10f, padH = 7f, padV = 3f),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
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

            if (m.inputs.isEmpty() && m.outputs.isEmpty()) addBadge("Wiki Est.", palette.f2pSoft, palette.f2p)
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
            if (reqQuestCount > 0) addBadge(if (reqQuestCount == 1) "QUEST" else "$reqQuestCount Q", palette.warningSoft, palette.warning)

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
    // TAB 5: PROFILE (Character + Bond Goal + Guardrails + Pricing + Appearance)
    // -------------------------------------------------------------------------
    private fun renderProfileTab() {
        contentHost.removeAllViews()
        val p = controller.profile
        val s = controller.settings
        val bs = controller.bondState
        val w = bs.wellness

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(this@MainActivity, 14f)
            setPadding(pad, pad, pad, UiTheme.dp(this@MainActivity, 24f))
        }

        body.addView(UiTheme.label(this, "Profile & Setup", 22f, palette.textPrimary, bold = true))
        body.addView(
            UiTheme.label(this, "Character stats, Bond guardrails, quiet hours, live pricing & theme.", 12f, palette.textSecondary)
                .apply { setPadding(0, UiTheme.dp(this@MainActivity, 2f), 0, UiTheme.dp(this@MainActivity, 12f)) }
        )

        fun cardBox(iconRes: Int, title: String): LinearLayout {
            return UiTheme.card(this, palette, 16f, 14f).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = UiTheme.dp(this@MainActivity, 11f) }
                addView(UiTheme.sectionHeader(this@MainActivity, palette, iconRes, title))
                addView(UiTheme.vSpace(this@MainActivity, 9f))
            }
        }

        // 1. Character Hero Card
        val activePool = controller.computedAll.filter { !it.method.obsolete }
        val unlockedCount = activePool.count {
            it.unlockStatus == UnlockStatus.UNLOCKED || it.unlockStatus == UnlockStatus.REC_MISSING
        }
        val frac = if (activePool.isNotEmpty()) unlockedCount.toFloat() / activePool.size else 0f

        val hero = cardBox(R.drawable.ic_character, "MY CHARACTER")
        val statRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun addHeroStat(lbl: String, value: String, color: Int) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(UiTheme.label(this, lbl, 10f, palette.textMuted, bold = true))
            col.addView(UiTheme.label(this, value, 19f, color, bold = true, tabular = true))
            statRow.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        addHeroStat("TOTAL LEVEL", "${p.totalLevel}", palette.accent)
        addHeroStat("COMBAT", "${p.combatLevel}", palette.textPrimary)
        addHeroStat("UNLOCKED", "$unlockedCount/${activePool.size}", palette.profit)
        hero.addView(statRow)
        hero.addView(
            ProgressPillBar(this).apply {
                setState(frac, palette.profit, palette.surfaceAlt)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this@MainActivity, 8f)).apply {
                    topMargin = UiTheme.dp(this@MainActivity, 10f)
                    bottomMargin = UiTheme.dp(this@MainActivity, 10f)
                }
            }
        )

        val hsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val rsnEt = EditText(this).apply {
            hint = "Enter OSRS Username (RSN)"
            setText(p.rsn)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textMuted)
            isSingleLine = true
            textSize = 13.5f
            background = UiTheme.roundedBg(this@MainActivity, palette.surfaceAlt, 10f, palette.stroke, 1f)
            setPadding(UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 9f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 9f))
        }
        hsRow.addView(rsnEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = UiTheme.dp(this@MainActivity, 8f) })
        hsRow.addView(
            UiTheme.primaryButton(this, palette, if (controller.isLookingUpPlayer) "..." else "Fetch") {
                val rsn = rsnEt.text.toString().trim()
                if (rsn.isNotEmpty()) controller.lookupHiscores(rsn) { }
                else Toast.makeText(this, "Enter an RSN first", Toast.LENGTH_SHORT).show()
            }
        )
        hero.addView(hsRow)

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
        hero.addView(presetRow)
        hero.addView(UiTheme.vSpace(this, 8f))

        fun addPrefSwitch(parent: LinearLayout, lbl: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, UiTheme.dp(this@MainActivity, 3f), 0, UiTheme.dp(this@MainActivity, 3f))
            }
            r.addView(UiTheme.label(this, lbl, 13f, palette.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(Switch(this).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            })
            parent.addView(r)
        }
        addPrefSwitch(hero, "Membership active (P2P mode)", p.isMember) {
            controller.updateProfile(p.copy(isMember = it))
        }
        addPrefSwitch(hero, "Require recommended skill levels", p.requireRecommended) {
            controller.updateProfile(p.copy(requireRecommended = it))
        }

        hero.addView(UiTheme.label(this, "Comfort Effort (Smart Match)", 12f, palette.textMuted, bold = true).apply {
            setPadding(0, UiTheme.dp(this@MainActivity, 6f), 0, UiTheme.dp(this@MainActivity, 6f))
        })
        val efRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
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
        hero.addView(efRow)
        body.addView(hero)

        // 2. Bond Goal & Account Unlocks
        val bondCard = cardBox(R.drawable.ic_tab_bonder, "BOND GOAL & ACCOUNT UNLOCKS")
        fun valueBtnRow(lbl: String, valStr: String, btnText: String, onClick: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, UiTheme.dp(this@MainActivity, 3f), 0, UiTheme.dp(this@MainActivity, 5f))
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            left.addView(UiTheme.label(this, lbl, 11f, palette.textMuted))
            left.addView(UiTheme.label(this, valStr, 14f, palette.textPrimary, bold = true, tabular = true))
            r.addView(left)
            r.addView(UiTheme.secondaryButton(this, palette, btnText, onClick))
            bondCard.addView(r)
        }
        valueBtnRow("Bond Vault GP", Formatters.formatGpExact(bs.vaultGp), "Edit") {
            BonderDialogs.showGpInput(this, palette, "Bond Vault GP", "e.g. 6.5m", Formatters.formatGpExact(bs.vaultGp).replace(" gp", "")) { gp ->
                controller.updateBondState { it.copy(vaultGp = gp) }
            }
        }
        valueBtnRow("Est. Passive Flips / Day", Formatters.formatGp(bs.passiveFlipGpPerDay), "Edit") {
            BonderDialogs.showGpInput(this, palette, "Passive Flip GP / Day", "e.g. 300k", Formatters.formatGpExact(bs.passiveFlipGpPerDay).replace(" gp", "")) { gp ->
                controller.updateBondState { it.copy(passiveFlipGpPerDay = gp) }
            }
        }
        val dRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiTheme.dp(this@MainActivity, 4f), 0, UiTheme.dp(this@MainActivity, 4f))
        }
        dRow.addView(
            UiTheme.label(this, "Membership Left: ${bs.membershipDaysLeft}d (Funded: ${bs.bondsFunded})", 13f, palette.textPrimary, tabular = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        dRow.addView(UiTheme.secondaryButton(this, palette, "-1d") {
            controller.updateBondState { it.copy(membershipDaysLeft = (it.membershipDaysLeft - 1).coerceAtLeast(0)) }
        })
        dRow.addView(UiTheme.hSpace(this, 6f))
        dRow.addView(UiTheme.secondaryButton(this, palette, "+1d") {
            controller.updateBondState { it.copy(membershipDaysLeft = (it.membershipDaysLeft + 1).coerceAtMost(365)) }
        })
        bondCard.addView(dRow)
        bondCard.addView(UiTheme.divider(this, palette, 8f))

        val pRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pRow.addView(
            UiTheme.label(this, "Herb Patches: ${bs.herbPatches}", 13f, palette.textPrimary, bold = true, tabular = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        pRow.addView(UiTheme.secondaryButton(this, palette, "-") {
            controller.updateBondState { it.copy(herbPatches = (it.herbPatches - 1).coerceIn(4, 10)) }
        })
        pRow.addView(UiTheme.hSpace(this, 6f))
        pRow.addView(UiTheme.secondaryButton(this, palette, "+") {
            controller.updateBondState { it.copy(herbPatches = (it.herbPatches + 1).coerceIn(4, 10)) }
        })
        bondCard.addView(pRow)

        bondCard.addView(UiTheme.label(this, "Varrock Diary (Zaff's Battlestaves)", 12f, palette.textMuted, bold = true).apply {
            setPadding(0, UiTheme.dp(this@MainActivity, 9f), 0, UiTheme.dp(this@MainActivity, 6f))
        })
        val diaryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        DiaryTier.entries.forEachIndexed { idx, tier ->
            if (idx > 0) diaryRow.addView(UiTheme.hSpace(this, 4f))
            diaryRow.addView(
                UiTheme.filterPill(this, palette, tier.shortLabel, bs.varrockDiary == tier) {
                    controller.updateBondState { it.copy(varrockDiary = tier) }
                }.apply {
                    setPadding(UiTheme.dp(this@MainActivity, 4f), UiTheme.dp(this@MainActivity, 6f), UiTheme.dp(this@MainActivity, 4f), UiTheme.dp(this@MainActivity, 6f))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
        }
        bondCard.addView(diaryRow)
        bondCard.addView(UiTheme.vSpace(this, 6f))
        addPrefSwitch(bondCard, "Kingdom of Miscellania unlocked", bs.miscellaniaUnlocked) {
            controller.updateBondState { st -> st.copy(miscellaniaUnlocked = it) }
        }
        addPrefSwitch(bondCard, "NMZ Daily Herb Boxes unlocked", bs.nmzHerbBoxesUnlocked) {
            controller.updateBondState { st -> st.copy(nmzHerbBoxesUnlocked = it) }
        }
        body.addView(bondCard)

        // 3. Healthy Play Guardrails & Quiet Hours
        val wellCard = cardBox(R.drawable.ic_heart, "HEALTHY PLAY & QUIET HOURS")
        wellCard.addView(UiTheme.label(this, "Daily Active Play Cap", 12.5f, palette.textPrimary, bold = true))
        wellCard.addView(UiTheme.vSpace(this, 6f))
        val capRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(10, 15, 20, 30, 45, 60).forEachIndexed { idx, mins ->
            if (idx > 0) capRow.addView(UiTheme.hSpace(this, 4f))
            capRow.addView(
                UiTheme.filterPill(this, palette, "${mins}m", w.dailyCapMinutes == mins) {
                    controller.updateBondState { it.copy(wellness = it.wellness.copy(dailyCapMinutes = mins)) }
                }.apply {
                    setPadding(UiTheme.dp(this@MainActivity, 3f), UiTheme.dp(this@MainActivity, 6f), UiTheme.dp(this@MainActivity, 3f), UiTheme.dp(this@MainActivity, 6f))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
        }
        wellCard.addView(capRow)
        wellCard.addView(UiTheme.vSpace(this, 9f))

        wellCard.addView(UiTheme.label(this, "Rest Days Per Week", 12.5f, palette.textPrimary, bold = true))
        wellCard.addView(UiTheme.vSpace(this, 6f))
        val restRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(0, 1, 2, 3).forEachIndexed { idx, days ->
            if (idx > 0) restRow.addView(UiTheme.hSpace(this, 6f))
            restRow.addView(
                UiTheme.filterPill(this, palette, "$days d/wk", w.restDaysPerWeek == days) {
                    controller.updateBondState { it.copy(wellness = it.wellness.copy(restDaysPerWeek = days)) }
                }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            )
        }
        wellCard.addView(restRow)
        wellCard.addView(UiTheme.divider(this, palette, 9f))

        addPrefSwitch(wellCard, "Quiet Hours (Sleep Protection)", w.quietNotifications) {
            controller.updateBondState { st -> st.copy(wellness = st.wellness.copy(quietNotifications = it)) }
        }
        fun timeTile(caption: String, timeStr: String, onClick: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                background = UiTheme.rippleBg(this@MainActivity, palette.surfaceAlt, palette.ripple, 11f, palette.stroke, 1f)
                setPadding(UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 8f), UiTheme.dp(this@MainActivity, 12f), UiTheme.dp(this@MainActivity, 8f))
                isClickable = true
                setOnClickListener { onClick() }
                addView(UiTheme.label(this@MainActivity, caption, 10.5f, palette.textMuted))
                addView(UiTheme.label(this@MainActivity, timeStr, 15.5f, palette.accent, bold = true, tabular = true))
            }
        }
        val wsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiTheme.dp(this@MainActivity, 5f)
                bottomMargin = UiTheme.dp(this@MainActivity, 7f)
            }
        }
        wsRow.addView(timeTile("Wake Up", OsrsMath.formatMinuteOfDay(w.wakeStartMinutes)) {
            BonderDialogs.showTimePicker(this, "Wake Time (alerts start)", w.wakeStartMinutes) { mins ->
                controller.updateBondState { it.copy(wellness = it.wellness.copy(wakeStartMinutes = mins)) }
            }
        })
        wsRow.addView(UiTheme.hSpace(this, 8f))
        wsRow.addView(timeTile("Sleep Time", OsrsMath.formatMinuteOfDay(w.wakeEndMinutes)) {
            BonderDialogs.showTimePicker(this, "Sleep Time (alerts pause)", w.wakeEndMinutes) { mins ->
                controller.updateBondState { it.copy(wellness = it.wellness.copy(wakeEndMinutes = mins)) }
            }
        })
        wellCard.addView(wsRow)

        addPrefSwitch(wellCard, "Work / Study Focus Block", w.focusBlockEnabled) {
            controller.updateBondState { st -> st.copy(wellness = st.wellness.copy(focusBlockEnabled = it)) }
        }
        if (w.focusBlockEnabled) {
            val fRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = UiTheme.dp(this@MainActivity, 5f)
                    bottomMargin = UiTheme.dp(this@MainActivity, 5f)
                }
            }
            fRow.addView(timeTile("Focus Start", OsrsMath.formatMinuteOfDay(w.focusStartMinutes)) {
                BonderDialogs.showTimePicker(this, "Focus Block Start", w.focusStartMinutes) { mins ->
                    controller.updateBondState { it.copy(wellness = it.wellness.copy(focusStartMinutes = mins)) }
                }
            })
            fRow.addView(UiTheme.hSpace(this, 8f))
            fRow.addView(timeTile("Focus End", OsrsMath.formatMinuteOfDay(w.focusEndMinutes)) {
                BonderDialogs.showTimePicker(this, "Focus Block End", w.focusEndMinutes) { mins ->
                    controller.updateBondState { it.copy(wellness = it.wellness.copy(focusEndMinutes = mins)) }
                }
            })
            wellCard.addView(fRow)
        }
        addPrefSwitch(wellCard, "Include hourly Wiki guides in Bond plan", bs.includeHourlyInPlan) {
            controller.updateBondState { st -> st.copy(includeHourlyInPlan = it) }
        }
        addPrefSwitch(wellCard, "Show 20-20-20 break & eye tips", w.eyeBreakTips) {
            controller.updateBondState { st -> st.copy(wellness = st.wellness.copy(eyeBreakTips = it)) }
        }
        body.addView(wellCard)

        // 4. Skills Grid (24 skills)
        val skHdr = UiTheme.sectionHeader(this, palette, R.drawable.ic_cat_skilling, "SKILLS (TAP TO ADJUST LEVEL)")
        body.addView(skHdr)
        body.addView(UiTheme.vSpace(this, 8f))
        var row: LinearLayout? = null
        Skill.entries.forEachIndexed { idx, sk ->
            if (idx % 3 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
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
            cell.addView(SkillEmblemView(this).apply {
                configure(sk.shortName, sk.colorHex)
                val sz = UiTheme.dp(this@MainActivity, 28f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { rightMargin = UiTheme.dp(this@MainActivity, 7f) }
            })
            val txtCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            txtCol.addView(UiTheme.label(this, sk.shortName, 10.5f, palette.textMuted, bold = true))
            txtCol.addView(UiTheme.label(this, "$lvl", 15.5f, if (lvl >= 99) palette.accent else palette.textPrimary, bold = true, tabular = true))
            cell.addView(txtCol)
            row?.addView(
                cell,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx % 3 < 2) rightMargin = UiTheme.dp(this@MainActivity, 7f)
                }
            )
        }
        body.addView(UiTheme.vSpace(this, 8f))

        // 5. Dynamic GE Pricing & Appearance
        val priceCard = cardBox(R.drawable.ic_tab_market, "DYNAMIC GRAND EXCHANGE PRICING")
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
        priceCard.addView(UiTheme.label(this, s.priceMode.description, 11.5f, palette.textSecondary))
        priceCard.addView(UiTheme.vSpace(this, 6f))
        addPrefSwitch(priceCard, "Deduct 2% GE Tax (cap 5m, 150+ exempt)", s.applyGeTax) {
            controller.updateSettings(s.copy(applyGeTax = it))
        }
        priceCard.addView(UiTheme.vSpace(this, 6f))
        priceCard.addView(
            UiTheme.primaryButton(this, palette, if (controller.isRefreshingPrices) "Syncing..." else "Sync Live GE Prices & Bond Chart") {
                controller.refreshLivePrices()
            }
        )
        body.addView(priceCard)

        val themeCard = cardBox(R.drawable.ic_settings, "APPEARANCE")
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

        // 6. Top Picks + Data Management
        val activeUnlocked = controller.computedAll.filter {
            !it.method.obsolete &&
                (it.unlockStatus == UnlockStatus.UNLOCKED || it.unlockStatus == UnlockStatus.REC_MISSING) &&
                (p.isMember || !it.method.members)
        }
        val insightsCard = cardBox(R.drawable.ic_cat_misc, "TOP PICKS FOR YOUR CHARACTER")
        fun addPick(tag: String, c: ComputedMethod?, suffix: String = "/hr") {
            if (c == null) return
            val valNum = if (c.method.kind == GuideKind.RECURRING) c.netProfitPerRun else c.netProfitPerHour
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiTheme.rippleBg(this@MainActivity, palette.surfaceAlt, palette.ripple, 10f)
                setPadding(UiTheme.dp(this@MainActivity, 10f), UiTheme.dp(this@MainActivity, 8f), UiTheme.dp(this@MainActivity, 10f), UiTheme.dp(this@MainActivity, 8f))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = UiTheme.dp(this@MainActivity, 6f)
                }
                setOnClickListener { MethodDetailDialog.show(this@MainActivity, controller, palette, c.method.id) }
            }
            val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            l.addView(UiTheme.label(this, tag, 9.5f, palette.accent, bold = true))
            l.addView(UiTheme.label(this, c.method.title, 13f, palette.textPrimary, bold = true, maxLines = 1))
            r.addView(l, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(UiTheme.label(this, Formatters.formatGp(valNum, suffix = suffix), 13f, palette.profit, bold = true, tabular = true))
            insightsCard.addView(r)
        }
        addPick("BEST OVERALL", activeUnlocked.maxByOrNull { it.netProfitPerHour })
        addPick("BEST LOW-EFFORT / AFK", activeUnlocked.filter { it.method.effort == EffortLevel.LOW }.maxByOrNull { it.netProfitPerHour })
        addPick("BEST RECURRING RUN", activeUnlocked.filter { it.method.kind == GuideKind.RECURRING }.maxByOrNull { it.netProfitPerRun }, "/run")
        body.addView(insightsCard)

        val dataCard = cardBox(R.drawable.ic_trash, "DATA & OVERRIDES")
        dataCard.addView(
            UiTheme.label(
                this,
                "Dataset: ${controller.methods.size} Wiki guides · Custom rates: ${controller.customKph.size + bs.methodRateMultipliers.size} · Favs: ${controller.favorites.size} · Ledger: ${controller.ledger.size}",
                11.5f, palette.textSecondary, tabular = true
            ).apply { setPadding(0, 0, 0, UiTheme.dp(this@MainActivity, 9f)) }
        )
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            UiTheme.secondaryButton(this, palette, "Reset Rates") {
                controller.resetCustomKphs()
                Toast.makeText(this, "Reset custom rates", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = UiTheme.dp(this@MainActivity, 6f) }
        )
        btnRow.addView(
            UiTheme.secondaryButton(this, palette, "Clear Favs") {
                controller.clearFavorites()
                Toast.makeText(this, "Cleared favorites", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = UiTheme.dp(this@MainActivity, 6f) }
        )
        btnRow.addView(
            UiTheme.secondaryButton(this, palette, "Clear Log") {
                controller.clearLedger()
                Toast.makeText(this, "Cleared activity ledger", Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        dataCard.addView(btnRow)
        body.addView(dataCard)

        body.addView(
            UiTheme.label(
                this,
                "OSRS MoneyMaker v2.0 (with OSRS Bonder) · Guide data from Old School RuneScape Wiki (CC BY-NC-SA 3.0) · Live prices via prices.runescape.wiki · Official Jagex Hiscores API.",
                10.5f, palette.textMuted
            ).apply {
                gravity = Gravity.CENTER
                setPadding(UiTheme.dp(this@MainActivity, 8f), UiTheme.dp(this@MainActivity, 6f), UiTheme.dp(this@MainActivity, 8f), 0)
            }
        )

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
}

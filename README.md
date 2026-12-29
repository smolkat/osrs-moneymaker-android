# OSRS MoneyMaker (Android)

A fast, lightweight, dependency-free native Kotlin Android app combining the entire [Old School RuneScape Wiki Money Making Guide](https://oldschool.runescape.wiki/w/Money_making_guide) (659 guides & subpages) with the full **OSRS Bonder** sustainable bond-upkeep planner, live Bond market chart, passive GE flips scanner, and quiet-hours-safe reminders.

## Features

### 1. Explore — 659 OSRS Wiki Money Makers
- **Offline-Ready Dataset**: All 659 hourly, recurring, F2P/P2P, risky, untradeable, and archived guides bundled directly in `app/src/main/assets/mmg_data.json`.
- **Dynamic Live Profits**: Real-time prices from `prices.runescape.wiki` (`/latest`, `/1h`, `/6h`, `/24h`). Switch instantly between **Instant**, **Midpoint**, **1h Avg**, and **Optimistic** modes.
- **Exact Grand Exchange Tax & Fixed-Overhead Math**: Deducts 2% (floored, capped at 5M gp, ≥ 50 gp) honoring Coins (`995`), Old School Bonds (`13190`), and the verified **150-item Wiki tax-exempt list**. Fixed hourly costs (e.g. Blast Furnace 72k/hr coffer fee & stamina pots) stay constant when you adjust personal KPH/bars per hour.
- **Bond Micro-Session Launcher**: Every hourly guide shows `GP/min`, `15m`, and `30m` profit estimates with one-tap **Start 15m Timer** and **Log 15m** buttons straight to your Bond Vault.
- **Lightweight Category Icons & Smart Sorting**: Vector icons for Combat, Skilling, Processing, Collecting, Recurring, and Misc guides; Smart Match sorting, Almost (+5) unlock hints, F2P/Favs/Risky/Obsolete filters, and custom KPH adjuster.

### 2. Bonder — Sustainable Daily Bond Planner
- **Bond Runway Ring**: Custom `Canvas` ring tracking `vaultGp / live bond price`, runway days, membership days left, `+ Log GP`, `Set Vault`, and `Redeem Bond (+14d)`.
- **Shortest Path Today**: Adjusts your daily bond target across *active days only* (accounting for rest days/week and passive flip GP/day) and picks the fastest mix of ready recurring runs + optional healthy 15m micro-sessions from the 659-guide pool.
- **Live Active Session Timer**: Ticking `MM:SS` countdown with progress bar and 20-20-20 break/hydration wellness tips.
- **Balanced Streak & Undoable Ledger**: Track balanced days, breaks taken, and recent entries (tap any ledger row to undo and reverse its vault GP).

### 3. Recurring — Smart Tiers & Live Cooldowns
- **Auto-Picked Best Tiers**: Live **Herb Profit Rank** table across 10 herbs (scaled by your patch count), **Best Bird House Tier** (exact Wiki nest drop proportions), **Zaff's Battlestaves** (scaled by Varrock Diary), **NMZ Herb Boxes**, **Kingdom of Miscellania**, **Jute/Yanillian Hops**, **Cactus Spines**, **Thirus Dynamite**, **Brewing**, and **F2P First-Bond Launchpad**.
- **Deduplicated Wiki Recurring Guides**: All additional non-duplicate recurring guides from `mmg_data.json` with live cooldown bars and quiet-hours-safe completion reminders.
- **Closest Bond Upgrades**: Shows skill levels closest to unlocking higher GP/run routines.

### 4. Market — Full 500+ GE Flipper, 8-Slot Tracker & Live Bond Advisor
- **Flips (500+ Items + Add Any Wiki Item)**: Merged **GE Flipper** engine with 500 curated high-volume items plus live Wiki `/mapping` search to add any tradeable OSRS item. Features multi-timeframe **Technical Analysis** (7d/30d/90d `PriceHistoryChart`, MAD Z-Score spike traps, RSI-14, Bollinger `%B`, trend slope, trade verdict), `Safe TA` / `Fits Slot` / `Fits Stack` / `Fast` / `Hide Limit` filters, 9 sort options, 3-tier flip simulator (`Fast`, `Your Offer`, `Patient`), `CostBreakdownBar`, `VolumeFlowBar`, and quiet-hours-safe **4h Buy Limit** timers.
- **GE Slots (8-Slot Tracker)**: Track `Buying → Selling → Ready` offers with `CapitalAllocBar`, live market delta vs your offer price, `ProfitBarChart` ledger, and one-tap **Complete** that credits net profit straight into your **Bond Vault & Activity Ledger**.
- **Old School Bond (`13190`, 0% Tax) Advisor**: Custom `Canvas` 6h price history with fair-value band (30th–70th percentile), red MAD anomaly dots, RSI-14, Modified Z-Score, OLS trend slope %, timing verdict, live **Bond Buy Alert**, and curated passive bond flips.

### 5. Profile & Setup
- **OSRS Hiscores Import**: One-tap lookup for all 24 skills (including Sailing), presets (`Fresh`, `Mid 50s`, `Late 75s`, `Max 99s`), interactive skill sliders, membership toggle, and comfort effort.
- **Bond Guardrails & Quiet Hours**: Daily active play cap (`10m–60m`), rest days/week (`0–3`), 24h Wake/Sleep pickers, optional Work/Study Focus Block, Herb Patches (`4–10`), Varrock Diary (`None–Elite`), Miscellania & NMZ toggles.
- **Dynamic Runtime Theming**: System, Dark, AMOLED, and Light themes with Gold, Emerald, Sapphire, and Crimson accents.

## Architecture

Pure Kotlin + Android SDK (`minSdk 26`, `targetSdk 35`, `android.useAndroidX=false`, zero runtime third-party dependencies):

```text
app/src/main/
├── assets/mmg_data.json          # 659 normalized OSRS Wiki MMG guides
├── java/com/smolkat/osrsmoneymaker/
│   ├── core/                     # Pure Kotlin math, tax-exempt catalog, ProfitCalculator, BondPlanner, MarketAnalyzer
│   ├── data/                     # Asset repo, /latest+/1h+/6h+/24h+timeseries client, Hiscores, store & controller
│   ├── flipper/                  # 500+ GE Flipper engine, TechnicalAnalysis, FlipWikiClient, FlipStore & charts
│   ├── receiver/                 # RoutineReminderReceiver (quiet-hours-safe alerts)
│   ├── ui/                       # Theme, Canvas rings/bars/charts, Bonder/Recurring/Market tabs, dialogs
│   └── MainActivity.kt           # 5-tab shell (Explore, Bonder, Recurring, Market, Profile)
└── res/                          # Lightweight vector drawables & adaptive launcher icon
```

## Build & Download APK

Built automatically via GitHub Actions (`.github/workflows/build.yml`):

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
gh run download <RUN_ID> -R smolkat/osrs-moneymaker-android -n OSRSMoneyMaker-release-apk
```

Tagging a version (e.g., `git tag v2.0.0 && git push --tags`) triggers `.github/workflows/release.yml` to publish a GitHub Release with signed APKs and SHA-256 checksums.

## Attribution

- Guide metadata and baseline rates sourced from the [Old School RuneScape Wiki](https://oldschool.runescape.wiki/w/Money_making_guide) (CC BY-NC-SA 3.0).
- Live Grand Exchange prices and Bond history provided by the [OSRS Wiki Real-time Prices API](https://prices.runescape.wiki/).
- Character stats fetched from the official Old School RuneScape Hiscores API.
- Bond upkeep planner, market analyzer, and quiet-hours reminder engine merged from [osrs-bonder](https://github.com/smolkat/osrs-bonder).

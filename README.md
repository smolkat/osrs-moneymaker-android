# OSRS MoneyMaker (Android)

A fast, lightweight, dependency-free native Kotlin Android app mirroring the entire [Old School RuneScape Wiki Money Making Guide](https://oldschool.runescape.wiki/w/Money_making_guide) (659 guides & subpages) with **live dynamic profit calculations**, **exact 2% GE tax**, **OSRS Hiscores import**, and **intelligent character-level & effort filtering**.

## Features

- **All 659 Scraped Wiki Guides (Offline-Ready)**: Hourly, recurring, F2P/P2P, risky, untradeable, and archived guides bundled directly in `app/src/main/assets/mmg_data.json` (compressed inside the APK to keep the full release APK ~400 KB), with 94%+ of tradeable item flows mapped directly to live GE item IDs.
- **100% Dynamic Live Profits**: Pulls real-time prices from `prices.runescape.wiki/api/v1/osrs/latest` and `/1h`. Switch instantly between:
  - **Instant** (buy at high, sell at low — realistic right now)
  - **Midpoint** (average of instant high/low)
  - **1h Avg** (1-hour volume-weighted average)
  - **Optimistic** (buy at low, sell at high)
- **Exact Grand Exchange Tax**: Deducts 2% (rounded down, capped at 5,000,000 gp per item on items ≥ 50 gp), honoring Coins and the Wiki's exact `Items exempt from Grand Exchange tax` list (toggleable).
- **Intelligent Filtering & Smart Match Sorting**:
  - **Character Level Filter**: `Unlocked`, `Almost (+5)` (shows exact level gaps like `+3 SLY`), or `All Levels`, plus optional strict *Require recommended levels*.
  - **Effort Level**: Multi-select `Low / AFK`, `Moderate`, and `High`, plus a preferred comfort effort slider powering **Smart Match** scoring.
  - **Rich Filters & Sorting**: Search by title/boss/item/quest/location, F2P-only, Favorites, Category chips, Max Startup GP/hr cap, Hide Obsolete / Risky / Untradeable, and sort by Smart Match, Profit/hr, Eff. Profit/hr, Best Low-Effort, ROI %, XP/hr, Low Startup GP, Closest Unlock, or A–Z.
- **One-Tap OSRS Hiscores Lookup**: Enter your RSN to import all 24 skill levels (including Sailing) from the official Jagex Hiscores JSON endpoint, or adjust levels manually with presets (`Fresh`, `Mid 50s`, `Late 75s`, `Max 99s`).
- **Custom KPH / Rate Adjuster**: Every hourly guide lets you tweak your personal kills/actions per hour (`-10%`, `+10%`, or exact value) and recalculates inputs, outputs, GE tax, XP/hr, ROI, and net GP/hr live.
- **Recurring Runs Tracker**: Live-ticking cooldown tracker for birdhouses, herb runs, battlestaves, brewing, and dailies with profit/run, active time, and effective gp/hr.
- **Dynamic Runtime Theming**: System, Dark, AMOLED, and Light modes with Gold, Emerald, Sapphire, and Crimson accents — zero runtime third-party libraries.

## Architecture

Pure Kotlin + Android SDK (`minSdk 26`, `targetSdk 35`, `android.useAndroidX=false`):

```text
app/src/main/
├── assets/mmg_data.json          # 659 normalized OSRS Wiki MMG guides (ZIP-deflated in APK)
├── java/com/smolkat/osrsmoneymaker/
│   ├── core/                     # Pure Kotlin models, GE tax, profit engine, smart filter & formatter
│   ├── data/                     # Gzip asset repo, live GE price client, Hiscores client, store & controller
│   ├── ui/                       # Dynamic theme, custom Canvas bars/emblems, filter & detail dialogs
│   └── MainActivity.kt           # 4-tab shell (Explore, Character, Recurring, Settings)
└── res/                          # Vector-only drawables & adaptive launcher icon
```

## Build & Download APK

Built automatically via GitHub Actions (`.github/workflows/build.yml`):

```bash
# Run unit tests & build locally (requires Android SDK + JDK 17)
./gradlew testDebugUnitTest assembleDebug assembleRelease

# Or download the latest CI release APK with GitHub CLI
gh run download <RUN_ID> -R smolkat/osrs-moneymaker-android -n OSRSMoneyMaker-release-apk
```

Tagging a version (e.g., `git tag v1.0.0 && git push --tags`) triggers `.github/workflows/release.yml` to publish a GitHub Release with signed/debug-fallback APKs and SHA-256 checksums.

### Persistent Release Signing Secrets

Configure `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` in repository secrets so every CI build uses the same signing certificate (required for in-place Android updates without package-conflict errors).

## Attribution

- Guide metadata and baseline rates sourced from the [Old School RuneScape Wiki](https://oldschool.runescape.wiki/w/Money_making_guide) (CC BY-NC-SA 3.0).
- Live Grand Exchange prices provided by the [OSRS Wiki Real-time Prices API](https://prices.runescape.wiki/).
- Character stats fetched from the official Old School RuneScape Hiscores API.

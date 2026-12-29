package com.smolkat.osrsmoneymaker.core

enum class Skill(
    val displayName: String,
    val shortName: String,
    val colorHex: Int,
    val isCombat: Boolean = false
) {
    ATTACK("Attack", "ATK", 0xFF9B2C2C.toInt(), true),
    STRENGTH("Strength", "STR", 0xFF2F855A.toInt(), true),
    DEFENCE("Defence", "DEF", 0xFF4A7BB7.toInt(), true),
    HITPOINTS("Hitpoints", "HP", 0xFFC53030.toInt(), true),
    RANGED("Ranged", "RNG", 0xFF5A8A3C.toInt(), true),
    PRAYER("Prayer", "PRY", 0xFFD6B94D.toInt(), true),
    MAGIC("Magic", "MAG", 0xFF3B6FD4.toInt(), true),
    COOKING("Cooking", "CKG", 0xFF7B4FA3.toInt()),
    WOODCUTTING("Woodcutting", "WC", 0xFF7A5633.toInt()),
    FLETCHING("Fletching", "FLT", 0xFF2D8A7B.toInt()),
    FISHING("Fishing", "FSH", 0xFF4C86A8.toInt()),
    FIREMAKING("Firemaking", "FM", 0xFFD96B27.toInt()),
    CRAFTING("Crafting", "CRF", 0xFF9C784E.toInt()),
    SMITHING("Smithing", "SMT", 0xFF6B7280.toInt()),
    MINING("Mining", "MIN", 0xFF64748B.toInt()),
    HERBLORE("Herblore", "HRB", 0xFF228B22.toInt()),
    AGILITY("Agility", "AGI", 0xFF355C9C.toInt()),
    THIEVING("Thieving", "THV", 0xFF8B4789.toInt()),
    SLAYER("Slayer", "SLY", 0xFF4A4A4A.toInt()),
    FARMING("Farming", "FRM", 0xFF4F9A3F.toInt()),
    RUNECRAFT("Runecraft", "RC", 0xFFB8A038.toInt()),
    HUNTER("Hunter", "HNT", 0xFF7A6848.toInt()),
    CONSTRUCTION("Construction", "CON", 0xFFA67C52.toInt()),
    SAILING("Sailing", "SAI", 0xFF1D8FA8.toInt());

    companion object {
        fun fromName(raw: String): Skill? {
            val norm = raw.trim().lowercase()
            return when (norm) {
                "runecrafting", "runecraft" -> RUNECRAFT
                "defence", "defense" -> DEFENCE
                "hitpoints", "hp", "constitution" -> HITPOINTS
                "range", "ranged" -> RANGED
                else -> entries.firstOrNull {
                    it.displayName.lowercase() == norm || it.shortName.lowercase() == norm
                }
            }
        }
    }
}

enum class EffortLevel(val label: String, val shortLabel: String, val rank: Int) {
    LOW("Low / AFK", "LOW", 1),
    MODERATE("Moderate", "MOD", 2),
    HIGH("High / Active", "HIGH", 3),
    UNKNOWN("Varies", "VAR", 2);

    companion object {
        fun fromString(raw: String): EffortLevel {
            val s = raw.trim().lowercase()
            return when {
                s.contains("low") || s.contains("afk") || s.contains("none") -> LOW
                s.contains("high") || s.contains("very high") || s.contains("extreme") -> HIGH
                s.contains("moderate") || s.contains("medium") || s.contains("med") -> MODERATE
                else -> UNKNOWN
            }
        }
    }
}

enum class MethodCategory(val label: String) {
    ALL("All"),
    COMBAT("Combat"),
    SKILLING("Skilling"),
    PROCESSING("Processing"),
    COLLECTING("Collecting"),
    RECURRING("Recurring"),
    MISC("Misc");

    companion object {
        fun fromString(raw: String): MethodCategory {
            val s = raw.trim().lowercase()
            return when {
                s.contains("combat") -> COMBAT
                s.contains("recurr") -> RECURRING
                s.contains("process") -> PROCESSING
                s.contains("collect") -> COLLECTING
                s.contains("skill") -> SKILLING
                else -> MISC
            }
        }
    }
}

enum class GuideKind {
    HOURLY,
    RECURRING,
    UNTRADEABLE,
    EXTRA;

    companion object {
        fun fromString(raw: String): GuideKind = when (raw.lowercase()) {
            "recurring" -> RECURRING
            "untradeable" -> UNTRADEABLE
            "extra" -> EXTRA
            else -> HOURLY
        }
    }
}

enum class PriceMode(val label: String, val shortLabel: String, val description: String) {
    INSTANT("Instant", "Instant", "Buys at high, sells at low (realistic right now)"),
    MID("Midpoint", "Mid", "Average of high and low instant prices"),
    AVG_1H("1h Avg", "1h Avg", "1-hour volume-weighted Grand Exchange averages"),
    OPTIMISTIC("Optimistic", "Opt", "Buys at low, sells at high (patient offers)")
}

enum class SortMode(val label: String) {
    SMART("Smart Match"),
    PROFIT_HR("Profit / hr"),
    RECURRING_EFF("Eff. Profit / hr"),
    LOW_EFFORT("Best Low-Effort"),
    ROI("ROI %"),
    XP_HR("Total XP / hr"),
    LOW_CAPITAL("Low Startup GP"),
    CLOSEST_UNLOCK("Closest Unlock"),
    ALPHA("A–Z")
}

enum class LevelFilterMode(val label: String) {
    UNLOCKED("Unlocked"),
    ALMOST("Almost (+5)"),
    ALL("All Levels")
}

enum class UnlockStatus(val label: String) {
    UNLOCKED("Ready"),
    REC_MISSING("Playable"),
    ALMOST_THERE("Almost"),
    LOCKED("Locked")
}

data class ParsedQuest(
    val text: String,
    val isOptional: Boolean
)

object RequirementClassifier {
    private val OPTIONAL_HINTS = listOf(
        "optional",
        "recommended",
        "if you choose",
        "if using",
        "for fairy rings",
        "for royal seed pod",
        "will help"
    )

    fun classifyQuest(raw: String): ParsedQuest {
        val clean = raw.trim()
        val low = clean.lowercase()
        val isOpt = OPTIONAL_HINTS.any { low.contains(it) } && !low.contains("(required)")
        return ParsedQuest(text = clean, isOptional = isOpt)
    }

    fun countRequiredQuests(quests: List<String>): Int =
        quests.count { !classifyQuest(it).isOptional }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    AMOLED("AMOLED"),
    LIGHT("Light")
}

enum class AccentPalette(val label: String, val hex: Int, val darkHex: Int) {
    GOLD("Gold", 0xFFE5B33E.toInt(), 0xFFB8860B.toInt()),
    EMERALD("Emerald", 0xFF34D399.toInt(), 0xFF059669.toInt()),
    SAPPHIRE("Sapphire", 0xFF60A5FA.toInt(), 0xFF2563EB.toInt()),
    CRIMSON("Crimson", 0xFFF87171.toInt(), 0xFFDC2626.toInt())
}

data class ItemPriceQuote(
    val high: Long = 0L,
    val low: Long = 0L,
    val highTime: Long = 0L,
    val lowTime: Long = 0L,
    val avg6hHigh: Long = 0L,
    val avg6hLow: Long = 0L,
    val avg24hHigh: Long = 0L,
    val avg24hLow: Long = 0L,
    val vol1hHigh: Long = 0L,
    val vol1hLow: Long = 0L,
    val vol24hHigh: Long = 0L,
    val vol24hLow: Long = 0L
) {
    val mid: Long
        get() = when {
            high > 0L && low > 0L -> (high + low) / 2L
            high > 0L -> high
            low > 0L -> low
            avg24hHigh > 0L && avg24hLow > 0L -> (avg24hHigh + avg24hLow) / 2L
            else -> 0L
        }

    val totalVol24h: Long get() = vol24hHigh + vol24hLow
    val totalVol1h: Long get() = vol1hHigh + vol1hLow
}

data class ItemFlow(
    val itemId: Int,
    val name: String,
    val qty: Double,
    val perKill: Boolean,
    val fallbackUnitPrice: Long,
    val taxExempt: Boolean
)

data class SkillReq(
    val skill: Skill,
    val level: Int,
    val recommended: Boolean = false,
    val isOr: Boolean = false
)

data class XpGain(
    val skill: Skill,
    val xpPerHour: Double
)

data class MoneyMethod(
    val id: String,
    val title: String,
    val wikiTitle: String,
    val kind: GuideKind,
    val category: MethodCategory,
    val skillCategories: List<Skill>,
    val members: Boolean,
    val ironman: Boolean,
    val risky: Boolean,
    val obsolete: Boolean,
    val effort: EffortLevel,
    val kph: Double,
    val kphName: String,
    val isPerKill: Boolean,
    val activityMinutes: Double,
    val recurrenceHours: Double,
    val wikiProfit: Long,
    val location: String,
    val skills: List<SkillReq>,
    val quests: List<String>,
    val items: List<String>,
    val other: List<String>,
    val xpRates: List<XpGain>,
    val inputs: List<ItemFlow>,
    val outputs: List<ItemFlow>,
    val details: String
)

data class SkillGap(
    val skill: Skill,
    val required: Int,
    val current: Int,
    val recommended: Boolean
) {
    val deficit: Int get() = (required - current).coerceAtLeast(0)
}

data class ComputedItemLine(
    val flow: ItemFlow,
    val qtyPerHour: Double,
    val unitPrice: Long,
    val unitTax: Long,
    val totalValuePerHour: Long,
    val totalTaxPerHour: Long,
    val isLive: Boolean
)

data class ComputedMethod(
    val method: MoneyMethod,
    val activeKph: Double,
    val hasCustomKph: Boolean,
    val grossOutputPerHour: Long,
    val taxPerHour: Long,
    val inputCostPerHour: Long,
    val netProfitPerHour: Long,
    val netProfitPerRun: Long,
    val effectiveProfitPerHour: Long,
    val startupCapital: Long,
    val roiPercent: Double,
    val totalXpPerHour: Long,
    val gpPerXp: Double,
    val profitDeltaVsWiki: Long,
    val liveCoverage: Float,
    val unlockStatus: UnlockStatus,
    val missingRequired: List<SkillGap>,
    val missingRecommended: List<SkillGap>,
    val smartScore: Double,
    val inputLines: List<ComputedItemLine>,
    val outputLines: List<ComputedItemLine>
) {
    val primaryProfit: Long
        get() = if (method.kind == GuideKind.RECURRING && effectiveProfitPerHour != 0L) {
            effectiveProfitPerHour
        } else {
            netProfitPerHour
        }

    val totalMissingLevels: Int
        get() = missingRequired.sumOf { it.deficit }
}

data class PlayerProfile(
    val rsn: String = "",
    val levels: Map<Skill, Int> = Skill.entries.associateWith { 1 },
    val isMember: Boolean = true,
    val comfortEffort: EffortLevel = EffortLevel.MODERATE,
    val requireRecommended: Boolean = false
) {
    fun levelOf(skill: Skill): Int = (levels[skill] ?: 1).coerceIn(1, 99)

    val totalLevel: Int
        get() = Skill.entries.sumOf { levelOf(it) }

    val combatLevel: Int
        get() {
            val att = levelOf(Skill.ATTACK)
            val str = levelOf(Skill.STRENGTH)
            val def = levelOf(Skill.DEFENCE)
            val hp = levelOf(Skill.HITPOINTS).coerceAtLeast(10)
            val pray = levelOf(Skill.PRAYER)
            val rng = levelOf(Skill.RANGED)
            val mag = levelOf(Skill.MAGIC)
            val base = 0.25 * (def + hp + (pray / 2))
            val melee = 0.325 * (att + str)
            val range = 0.325 * ((rng * 3) / 2)
            val mage = 0.325 * ((mag * 3) / 2)
            return (base + maxOf(melee, range, mage)).toInt().coerceIn(3, 126)
        }
}

data class FilterState(
    val query: String = "",
    val category: MethodCategory = MethodCategory.ALL,
    val levelMode: LevelFilterMode = LevelFilterMode.ALL,
    val allowedEfforts: Set<EffortLevel> = setOf(
        EffortLevel.LOW, EffortLevel.MODERATE, EffortLevel.HIGH, EffortLevel.UNKNOWN
    ),
    val sortMode: SortMode = SortMode.SMART,
    val f2pOnly: Boolean = false,
    val favoritesOnly: Boolean = false,
    val hideObsolete: Boolean = true,
    val hideRisky: Boolean = false,
    val hideUntradeable: Boolean = false,
    val profitableOnly: Boolean = false,
    val maxStartupGp: Long = 0L // 0 = no cap
)

data class AppSettings(
    val priceMode: PriceMode = PriceMode.MID,
    val applyGeTax: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accent: AccentPalette = AccentPalette.GOLD
)

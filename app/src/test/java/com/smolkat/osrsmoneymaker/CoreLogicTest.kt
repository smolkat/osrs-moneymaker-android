package com.smolkat.osrsmoneymaker

import com.smolkat.osrsmoneymaker.core.AppSettings
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.FilterState
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.ItemFlow
import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.LevelFilterMode
import com.smolkat.osrsmoneymaker.core.MethodCategory
import com.smolkat.osrsmoneymaker.core.MethodFilterEngine
import com.smolkat.osrsmoneymaker.core.MoneyMethod
import com.smolkat.osrsmoneymaker.core.PlayerProfile
import com.smolkat.osrsmoneymaker.core.PriceMode
import com.smolkat.osrsmoneymaker.core.ProfitCalculator
import com.smolkat.osrsmoneymaker.core.RequirementClassifier
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.SkillReq
import com.smolkat.osrsmoneymaker.core.SortMode
import com.smolkat.osrsmoneymaker.core.UnlockStatus
import com.smolkat.osrsmoneymaker.core.XpGain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    @Test
    fun geTaxFollowsExactOsrsRules() {
        assertEquals(0L, ProfitCalculator.geTaxPerItem(49L, 560, false))
        assertEquals(1L, ProfitCalculator.geTaxPerItem(50L, 560, false))
        assertEquals(20L, ProfitCalculator.geTaxPerItem(1000L, 560, false))
        // Floor rounding: 99 * 0.02 = 1.98 -> 1
        assertEquals(1L, ProfitCalculator.geTaxPerItem(99L, 560, false))
        // Cap at 5,000,000 gp for non-exempt high-value items
        assertEquals(5_000_000L, ProfitCalculator.geTaxPerItem(500_000_000L, 99999, false))
        // Verified wiki-exempt items (e.g., Twisted bow 20997, Old School Bond 13190) incur 0 tax
        assertEquals(0L, ProfitCalculator.geTaxPerItem(1_500_000_000L, 20997, false))
        // Coins and exempt items incur zero tax
        assertEquals(0L, ProfitCalculator.geTaxPerItem(1_000_000L, ProfitCalculator.COINS_ITEM_ID, false))
        assertEquals(0L, ProfitCalculator.geTaxPerItem(1_000_000L, 1985, true))
    }

    @Test
    fun dynamicPricingModesSwitchBuySellSpreadCorrectly() {
        val method = MoneyMethod(
            id = "test_alch",
            title = "Test Processing",
            wikiTitle = "Money making guide/Test Processing",
            kind = GuideKind.HOURLY,
            category = MethodCategory.PROCESSING,
            skillCategories = listOf(Skill.CRAFTING),
            members = true,
            ironman = false,
            risky = false,
            obsolete = false,
            effort = EffortLevel.LOW,
            kph = 100.0,
            kphName = "Items/hr",
            isPerKill = true,
            activityMinutes = 0.0,
            recurrenceHours = 0.0,
            wikiProfit = 50_000L,
            location = "GE",
            skills = listOf(SkillReq(Skill.CRAFTING, 40)),
            quests = emptyList(),
            items = emptyList(),
            other = emptyList(),
            xpRates = listOf(XpGain(Skill.CRAFTING, 50_000.0)),
            inputs = listOf(ItemFlow(1, "Input Item", 1.0, true, 1000L, false)),
            outputs = listOf(ItemFlow(2, "Output Item", 1.0, true, 1600L, false)),
            details = ""
        )
        val latest = mapOf(
            1 to ItemPriceQuote(high = 1100L, low = 900L),
            2 to ItemPriceQuote(high = 2000L, low = 1700L)
        )
        val avg1h = mapOf(
            1 to ItemPriceQuote(high = 1000L, low = 1000L),
            2 to ItemPriceQuote(high = 1800L, low = 1800L)
        )
        val profile = PlayerProfile(levels = mapOf(Skill.CRAFTING to 50))

        // INSTANT: buy at high (1100), sell at low (1700), tax = 34 -> net = 566 * 100 = 56,600
        val instant = ProfitCalculator.compute(method, profile, latest, avg1h, AppSettings(PriceMode.INSTANT, true))
        assertEquals(56_600L, instant.netProfitPerHour)

        // MID: buy at 1000, sell at 1850, tax = 37 -> net = 813 * 100 = 81,300
        val mid = ProfitCalculator.compute(method, profile, latest, avg1h, AppSettings(PriceMode.MID, true))
        assertEquals(81_300L, mid.netProfitPerHour)

        // OPTIMISTIC: buy at low (900), sell at high (2000), tax = 40 -> net = 1060 * 100 = 106,000
        val opt = ProfitCalculator.compute(method, profile, latest, avg1h, AppSettings(PriceMode.OPTIMISTIC, true))
        assertEquals(106_000L, opt.netProfitPerHour)

        // AVG_1H without tax: (1800 - 1000) * 100 = 80,000
        val h1 = ProfitCalculator.compute(method, profile, latest, avg1h, AppSettings(PriceMode.AVG_1H, false))
        assertEquals(80_000L, h1.netProfitPerHour)

        // Custom KPH = 200 doubles hourly profit and XP
        val doubled = ProfitCalculator.compute(method, profile, latest, avg1h, AppSettings(PriceMode.MID, true), customKphOverride = 200.0)
        assertEquals(162_600L, doubled.netProfitPerHour)
        assertEquals(100_000L, doubled.totalXpPerHour)
    }

    @Test
    fun recurringEffectiveProfitCalculatesCorrectly() {
        val birdhouse = MoneyMethod(
            id = "birdhouse",
            title = "Bird house trapping",
            wikiTitle = "Money making guide/Bird house trapping",
            kind = GuideKind.RECURRING,
            category = MethodCategory.RECURRING,
            skillCategories = listOf(Skill.HUNTER),
            members = true,
            ironman = false,
            risky = false,
            obsolete = false,
            effort = EffortLevel.LOW,
            kph = 1.0,
            kphName = "Runs",
            isPerKill = false,
            activityMinutes = 2.0,
            recurrenceHours = 0.83,
            wikiProfit = 50_000L,
            location = "Fossil Island",
            skills = listOf(SkillReq(Skill.CRAFTING, 5)),
            quests = emptyList(),
            items = emptyList(),
            other = emptyList(),
            xpRates = emptyList(),
            inputs = listOf(ItemFlow(10, "Logs", 4.0, false, 1000L, false)),
            outputs = listOf(ItemFlow(20, "Nests", 10.0, false, 6000L, true)),
            details = ""
        )
        val computed = ProfitCalculator.compute(
            birdhouse,
            PlayerProfile(levels = mapOf(Skill.CRAFTING to 5)),
            emptyMap(),
            emptyMap(),
            AppSettings(PriceMode.MID, true)
        )
        // Net per run = 60,000 - 4,000 = 56,000; 2 min active -> 30 runs/hr -> 1,680,000 eff/hr
        assertEquals(56_000L, computed.netProfitPerRun)
        assertEquals(1_680_000L, computed.effectiveProfitPerHour)
    }

    @Test
    fun unlockStatusDetectsAlmostThereAndOrRequirements() {
        val base = MoneyMethod(
            id = "boss",
            title = "Test Boss",
            wikiTitle = "Money making guide/Test Boss",
            kind = GuideKind.HOURLY,
            category = MethodCategory.COMBAT,
            skillCategories = listOf(Skill.SLAYER),
            members = true,
            ironman = false,
            risky = false,
            obsolete = false,
            effort = EffortLevel.HIGH,
            kph = 20.0,
            kphName = "Kills/hr",
            isPerKill = true,
            activityMinutes = 0.0,
            recurrenceHours = 0.0,
            wikiProfit = 2_000_000L,
            location = "",
            skills = listOf(
                SkillReq(Skill.SLAYER, 75, recommended = false),
                SkillReq(Skill.ATTACK, 80, recommended = false, isOr = true),
                SkillReq(Skill.RANGED, 80, recommended = false, isOr = true),
                SkillReq(Skill.PRAYER, 70, recommended = true)
            ),
            quests = emptyList(),
            items = emptyList(),
            other = emptyList(),
            xpRates = emptyList(),
            inputs = emptyList(),
            outputs = emptyList(),
            details = ""
        )

        val almostProfile = PlayerProfile(levels = mapOf(Skill.SLAYER to 72, Skill.RANGED to 85, Skill.PRAYER to 70))
        val almost = ProfitCalculator.compute(base, almostProfile, emptyMap(), emptyMap(), AppSettings())
        assertEquals(UnlockStatus.ALMOST_THERE, almost.unlockStatus)
        assertEquals(1, almost.missingRequired.size)
        assertEquals(3, almost.missingRequired.first().deficit)

        val playableProfile = PlayerProfile(levels = mapOf(Skill.SLAYER to 75, Skill.RANGED to 82, Skill.PRAYER to 43))
        val playable = ProfitCalculator.compute(base, playableProfile, emptyMap(), emptyMap(), AppSettings())
        assertEquals(UnlockStatus.REC_MISSING, playable.unlockStatus)

        val strict = ProfitCalculator.compute(base, playableProfile.copy(requireRecommended = true), emptyMap(), emptyMap(), AppSettings())
        assertEquals(UnlockStatus.ALMOST_THERE, strict.unlockStatus)
    }

    @Test
    fun filterAndSmartSortPrioritizeMatchedLowEffortUnlocked() {
        val profile = PlayerProfile(
            levels = mapOf(Skill.COOKING to 50, Skill.SLAYER to 10),
            comfortEffort = EffortLevel.LOW
        )
        fun mk(id: String, profit: Long, effort: EffortLevel, reqSkill: Skill, reqLvl: Int, obsolete: Boolean = false) =
            ProfitCalculator.compute(
                MoneyMethod(
                    id = id, title = id, wikiTitle = "Money making guide/$id",
                    kind = GuideKind.HOURLY, category = MethodCategory.SKILLING,
                    skillCategories = listOf(reqSkill), members = false, ironman = false,
                    risky = false, obsolete = obsolete, effort = effort,
                    kph = 1.0, kphName = "Actions/hr", isPerKill = false,
                    activityMinutes = 0.0, recurrenceHours = 0.0, wikiProfit = profit,
                    location = "", skills = listOf(SkillReq(reqSkill, reqLvl)),
                    quests = emptyList(), items = emptyList(), other = emptyList(),
                    xpRates = emptyList(), inputs = emptyList(), outputs = emptyList(), details = ""
                ),
                profile, emptyMap(), emptyMap(), AppSettings()
            )

        val afkGood = mk("afk_good", 900_000L, EffortLevel.LOW, Skill.COOKING, 40)
        val highEffort = mk("high_effort", 1_000_000L, EffortLevel.HIGH, Skill.COOKING, 40)
        val locked = mk("locked", 5_000_000L, EffortLevel.LOW, Skill.SLAYER, 85)
        val obsolete = mk("old", 9_000_000L, EffortLevel.LOW, Skill.COOKING, 1, obsolete = true)

        val smart = MethodFilterEngine.filterAndSort(
            listOf(locked, highEffort, afkGood, obsolete),
            FilterState(sortMode = SortMode.SMART, hideObsolete = true),
            emptySet()
        )
        assertEquals(3, smart.size) // obsolete hidden
        assertEquals("afk_good", smart.first().method.id)

        val unlockedOnly = MethodFilterEngine.filterAndSort(
            listOf(locked, highEffort, afkGood),
            FilterState(levelMode = LevelFilterMode.UNLOCKED, allowedEfforts = setOf(EffortLevel.LOW)),
            emptySet()
        )
        assertEquals(listOf("afk_good"), unlockedOnly.map { it.method.id })
    }

    @Test
    fun formattersAndProfileCalculationsAreAccurate() {
        assertEquals("1.45m", Formatters.formatGp(1_450_000L))
        assertEquals("+420k/hr", Formatters.formatGp(420_000L, showPlus = true, suffix = "/hr"))
        assertEquals("-12.5k", Formatters.formatGp(-12_500L))
        assertEquals("2.50b", Formatters.formatGp(2_500_000_000L))
        assertEquals("Ready now!", Formatters.formatCountdownMillis(0L))
        assertEquals("1h 5m left", Formatters.formatCountdownMillis(3_900_000L))
        assertTrue(Formatters.formatDurationMinutes(1.5).contains("1m"))

        val maxed = PlayerProfile(levels = Skill.entries.associateWith { 99 })
        assertEquals(24 * 99, maxed.totalLevel)
        assertEquals(126, maxed.combatLevel)
    }

    @Test
    fun requirementClassifierSeparatesRequiredAndOptionalQuests() {
        val quests = listOf(
            "Bone Voyage",
            "Lost City (required)",
            "Started Fairytale II - Cure a Queen for fairy rings recommended",
            "Dream Mentor (optional)",
            "Partial completion of Making Friends with My Arm (optional)"
        )
        assertEquals(2, RequirementClassifier.countRequiredQuests(quests))
        assertEquals(false, RequirementClassifier.classifyQuest("Bone Voyage").isOptional)
        assertEquals(true, RequirementClassifier.classifyQuest("Dream Mentor (optional)").isOptional)
        assertEquals(false, RequirementClassifier.classifyQuest("Started Desert Treasure II (required)").isOptional)
    }
}

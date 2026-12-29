package com.smolkat.osrsmoneymaker

import com.smolkat.osrsmoneymaker.core.AppSettings
import com.smolkat.osrsmoneymaker.core.BondCatalog
import com.smolkat.osrsmoneymaker.core.BondPlanner
import com.smolkat.osrsmoneymaker.core.BondState
import com.smolkat.osrsmoneymaker.core.DailyStats
import com.smolkat.osrsmoneymaker.core.DiaryTier
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.FlipCandidateDef
import com.smolkat.osrsmoneymaker.core.ItemFlow
import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.MarketAnalyzer
import com.smolkat.osrsmoneymaker.core.MethodCategory
import com.smolkat.osrsmoneymaker.core.MoneyMethod
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.PlayerProfile
import com.smolkat.osrsmoneymaker.core.PriceMode
import com.smolkat.osrsmoneymaker.core.PricePoint
import com.smolkat.osrsmoneymaker.core.ProfitCalculator
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.SkillReq
import com.smolkat.osrsmoneymaker.core.WellnessSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class BonderIntegrationTest {

    @Test
    fun geTax_handlesExemptListBondsCoinsAndCap() {
        assertEquals(0L, OsrsMath.geTaxPerUnit(49L, 99999))
        assertEquals(0L, OsrsMath.geTaxPerUnit(12_000_000L, OsrsMath.BOND_ITEM_ID))
        assertEquals(0L, OsrsMath.geTaxPerUnit(1_000_000L, OsrsMath.COINS_ITEM_ID))
        // Verified Wiki tax-exempt ID (e.g. Old School Bond 13190, Twisted bow 20997, Rune arrow 882/etc.)
        assertEquals(0L, OsrsMath.geTaxPerUnit(1_500_000_000L, 20997))
        assertEquals(0L, OsrsMath.geTaxPerUnit(500L, 1515)) // Yew logs exempt
        assertEquals(20L, OsrsMath.geTaxPerUnit(1_000L, 99999))
        assertEquals(5_000_000L, OsrsMath.geTaxPerUnit(300_000_000L, 99999))
    }

    @Test
    fun profitCalculator_keepsFixedHourlyOverheadUnscaledOnCustomKph() {
        val bfAddy = MoneyMethod(
            id = "bf_addy",
            title = "Smelting adamantite bars at Blast Furnace",
            wikiTitle = "Money making guide/Smelting adamantite bars at Blast Furnace",
            kind = GuideKind.HOURLY,
            category = MethodCategory.PROCESSING,
            skillCategories = listOf(Skill.SMITHING),
            members = true,
            ironman = false,
            risky = false,
            obsolete = false,
            effort = EffortLevel.HIGH,
            kph = 2700.0,
            kphName = "Bars/hr",
            isPerKill = true,
            activityMinutes = 0.0,
            recurrenceHours = 0.0,
            wikiProfit = 1_900_000L,
            location = "Blast Furnace",
            skills = listOf(SkillReq(Skill.SMITHING, 70)),
            quests = emptyList(),
            items = emptyList(),
            other = emptyList(),
            xpRates = emptyList(),
            inputs = listOf(
                ItemFlow(449, "Adamantite ore", 1.0, perKill = true, fallbackUnitPrice = 550L, taxExempt = false),
                ItemFlow(453, "Coal", 3.0, perKill = true, fallbackUnitPrice = 143L, taxExempt = false),
                ItemFlow(995, "Coins", 72_000.0, perKill = false, fallbackUnitPrice = 1L, taxExempt = true),
                ItemFlow(12625, "Stamina potion(4)", 9.0, perKill = false, fallbackUnitPrice = 2883L, taxExempt = false)
            ),
            outputs = listOf(
                ItemFlow(2361, "Adamantite bar", 1.0, perKill = true, fallbackUnitPrice = 1735L, taxExempt = false)
            ),
            details = ""
        )
        val profile = PlayerProfile(levels = mapOf(Skill.SMITHING to 80))
        val full = ProfitCalculator.compute(bfAddy, profile, emptyMap(), emptyMap(), AppSettings())
        // Gross = 2700 * 1735 = 4,684,500; tax = 2700 * 34 = 91,800
        // In = 2700 * (550 + 429) + 72,000 + 25,947 = 2,741,247
        // Net = 1,851,453
        assertEquals(1_851_453L, full.netProfitPerHour)

        // At half bars/hr (1350), ore & bars halve while 72k coffer + 9 stamina stay FIXED!
        val half = ProfitCalculator.compute(bfAddy, profile, emptyMap(), emptyMap(), AppSettings(), customKphOverride = 1350.0)
        val expectedHalfIn = (1350L * (550L + 429L)) + 72_000L + (9L * 2883L)
        assertEquals(expectedHalfIn, half.inputCostPerHour)
    }

    @Test
    fun parseGp_andBreakEvenSell_workCorrectly() {
        assertEquals(11_500_000L, OsrsMath.parseGp("11.5m"))
        assertEquals(750_000L, OsrsMath.parseGp("750k"))
        assertEquals(1_200_000_000L, OsrsMath.parseGp("1.2B"))
        assertEquals(10_500_000L, OsrsMath.parseGp("10,500,000 gp"))
        assertNull(OsrsMath.parseGp("nope"))
        assertNull(OsrsMath.parseGp("-5m"))

        val be = OsrsMath.breakEvenSell(7_500L, itemId = 99999)
        assertTrue(OsrsMath.netSalePerUnit(be, itemId = 99999) >= 7_500L)
        assertTrue(OsrsMath.netSalePerUnit(be - 1L, itemId = 99999) < 7_500L)
        assertEquals(10_500_000L, OsrsMath.breakEvenSell(10_500_000L, itemId = OsrsMath.BOND_ITEM_ID))
    }

    @Test
    fun quietHours_clampsNightAndFocusAlerts() {
        val w = WellnessSettings(
            wakeStartMinutes = 8 * 60,
            wakeEndMinutes = 22 * 60 + 30,
            focusBlockEnabled = true,
            focusStartMinutes = 9 * 60,
            focusEndMinutes = 17 * 60,
            quietNotifications = true
        )
        assertTrue(OsrsMath.isMinuteQuiet(3 * 60, w))
        assertTrue(OsrsMath.isMinuteQuiet(11 * 60, w))
        assertFalse(OsrsMath.isMinuteQuiet(19 * 60, w))

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 2)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val clamped = OsrsMath.clampNotificationTime(cal.timeInMillis, w)
        val out = Calendar.getInstance().apply { timeInMillis = clamped }
        assertEquals(8, out.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, out.get(Calendar.MINUTE))
    }

    @Test
    fun marketAnalyzer_detectsGoodBuyWindowAndSpike() {
        val stable = (1..25).map { i ->
            PricePoint(i * 3600L, 10_000_000L, 10_100_000L, 100L, 100L)
        }
        val dipped = MarketAnalyzer.analyzeBondTiming(
            ItemPriceQuote(high = 9_100_000L, low = 9_000_000L),
            stable + PricePoint(26 * 3600L, 9_900_000L, 10_000_000L, 100L, 100L)
        )
        assertEquals("Good Buy Window", dipped.verdict)
        assertTrue(dipped.scoreTone > 0)

        val spikedHistory = (1..20).map { i ->
            val base = 9_800_000L + (i % 3) * 80_000L
            PricePoint(i * 3600L, base, base + 100_000L, 100L, 100L)
        } + PricePoint(21 * 3600L, 12_500_000L, 12_700_000L, 100L, 100L)
        val spiked = MarketAnalyzer.analyzeBondTiming(
            ItemPriceQuote(high = 12_700_000L, low = 12_500_000L),
            spikedHistory
        )
        assertTrue(spiked.scoreTone < 0)
        assertTrue(spiked.anomalyIndices.isNotEmpty())
    }

    @Test
    fun flipEvaluator_respectsCapitalAndTax() {
        val latest = mapOf(
            560 to ItemPriceQuote(high = 200L, low = 185L, vol24hHigh = 2_000_000L, vol24hLow = 2_000_000L),
            561 to ItemPriceQuote(high = 100L, low = 100L, vol24hHigh = 2_000_000L, vol24hLow = 2_000_000L)
        )
        val res = MarketAnalyzer.evaluateFlipCandidates(
            candidates = listOf(
                FlipCandidateDef(560, "Death rune", "Runes", 18000, false, 185, 200, 4_000_000),
                FlipCandidateDef(561, "Nature rune", "Runes", 18000, false, 100, 100, 4_000_000)
            ),
            latestPrices = latest,
            avg1hPrices = emptyMap(),
            capitalGp = 1_000_000L,
            membersOnlyAllowed = false,
            priceMode = PriceMode.INSTANT
        )
        val death = res.first { it.def.id == 560 }
        val nature = res.first { it.def.id == 561 }
        assertTrue(death.suggestedQty <= (1_000_000L / 185L).toInt())
        assertTrue(death.isSafe)
        assertFalse(nature.isSafe)
        assertTrue(nature.netProfitPerUnit < 0L)
    }

    @Test
    fun bondPlanner_adjustsForRestDaysAndMarksTargetMet() {
        val profile = PlayerProfile(levels = Skill.entries.associateWith { 60 })
        val bs = BondState(
            varrockDiary = DiaryTier.HARD,
            herbPatches = 8,
            passiveFlipGpPerDay = 200_000L,
            wellness = WellnessSettings(dailyCapMinutes = 20, restDaysPerWeek = 2)
        )
        val routines = BondPlanner.evaluateCuratedRoutines(
            emptyMap(), emptyMap(), profile, AppSettings(), bs, emptyMap(), emptySet(), 1_000_000L
        )
        assertNotNull(routines.firstOrNull { it.def.id == "best_herb_run" })
        assertNotNull(routines.firstOrNull { it.def.id == "best_birdhouse" })

        val plan = BondPlanner.buildDailyPlan(
            12_000_000L, routines, emptyList(), profile, bs, emptySet(), DailyStats("2026-12-30")
        )
        assertEquals(10, plan.activeDaysPerBond)
        assertEquals(1_200_000L, plan.adjustedDailyTargetGp)
        assertEquals(1_000_000L, plan.activeNeededGp)
        assertFalse(plan.isTargetMet)
        assertTrue(plan.suggestedRuns.isNotEmpty())

        val done = BondPlanner.buildDailyPlan(
            12_000_000L, routines, emptyList(), profile, bs, emptySet(),
            DailyStats("2026-12-30", loggedGp = 1_050_000L, loggedMinutes = 12.0)
        )
        assertTrue(done.isTargetMet)
        assertTrue(done.headline.contains("Done for Today"))
    }

    @Test
    fun f2pHighAlch_andBirdhouse_andDeduplication() {
        val ha = BondCatalog.STANDALONE_ROUTINES.first { it.id == "f2p_high_alch" }
        val evHa = BondPlanner.evaluateRoutine(
            ha, emptyMap(), emptyMap(), PlayerProfile(), AppSettings(), BondState(), emptyMap(), 0L
        )
        assertEquals(-34_000L, evHa.netProfitGp)

        val bh = BondCatalog.BIRDHOUSE_RUNS.first { it.id == "bh_redwood" }
        val evBh = BondPlanner.evaluateRoutine(
            bh, emptyMap(), emptyMap(), PlayerProfile(levels = Skill.entries.associateWith { 99 }),
            AppSettings(), BondState(), emptyMap(), 0L
        )
        assertTrue(evBh.netProfitGp in 45_000L..60_000L)

        assertTrue(BondPlanner.isSupersededRecurringTitle("Farming herbs"))
        assertTrue(BondPlanner.isSupersededRecurringTitle("Bird house trapping"))
        assertTrue(BondPlanner.isSupersededRecurringTitle("Managing Miscellania"))
        assertFalse(BondPlanner.isSupersededRecurringTitle("Farming giant seaweed"))
    }
}

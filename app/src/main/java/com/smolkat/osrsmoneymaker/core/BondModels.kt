package com.smolkat.osrsmoneymaker.core

enum class DiaryTier(val label: String, val shortLabel: String, val rank: Int, val battlestaves: Int) {
    NONE("None", "None", 0, 0),
    EASY("Easy", "Easy", 1, 15),
    MEDIUM("Medium", "Med", 2, 30),
    HARD("Hard", "Hard", 3, 60),
    ELITE("Elite", "Elite", 4, 120);

    companion object {
        fun fromRank(rank: Int): DiaryTier = entries.firstOrNull { it.rank == rank } ?: NONE
    }
}

enum class MembershipMode(val label: String, val shortLabel: String) {
    P2P_SUSTAIN("P2P Sustain", "P2P"),
    F2P_LAUNCH("F2P First Bond", "F2P")
}

enum class RoutineKind(val label: String) {
    HOURLY("Recurring"),
    DAILY("Daily"),
    MULTI_DAY("48h"),
    F2P_SESSION("F2P Micro"),
    HOURLY_MMG("Wiki Guide")
}

enum class RoutineFilter(val label: String) {
    ALL("All"),
    READY("Ready"),
    RECURRING("Recurring"),
    DAILY("Daily"),
    F2P("F2P"),
    FAVORITES("Favs")
}

data class PricePoint(
    val timestampSec: Long,
    val avgLow: Long?,
    val avgHigh: Long?,
    val lowVol: Long,
    val highVol: Long
) {
    val mid: Long?
        get() = when {
            avgLow != null && avgHigh != null -> (avgLow + avgHigh) / 2L
            avgLow != null -> avgLow
            avgHigh != null -> avgHigh
            else -> null
        }
}

data class RoutineItemFlow(
    val itemId: Int,
    val name: String,
    val qty: Double,
    val fallbackPrice: Long,
    val taxExempt: Boolean = false,
    val perKill: Boolean = false
)

data class RoutineDef(
    val id: String,
    val title: String,
    val shortTitle: String,
    val kind: RoutineKind,
    val activeMinutes: Double,
    val cooldownHours: Double,
    val membersOnly: Boolean,
    val category: String,
    val reqSkills: Map<Skill, Int> = emptyMap(),
    val reqDiary: DiaryTier = DiaryTier.NONE,
    val note: String = "",
    val tip: String = "",
    val inputs: List<RoutineItemFlow> = emptyList(),
    val outputs: List<RoutineItemFlow> = emptyList(),
    val effort: EffortLevel = EffortLevel.LOW,
    val baseRate: Double = 0.0,
    val rateUnit: String = "",
    val wikiProfitPerHr: Long = 0L,
    val risky: Boolean = false,
    val herbTier: Boolean = false,
    val birdHouseTier: Boolean = false,
    val scalesWithHerbPatches: Boolean = false,
    val scalesWithVarrockDiary: Boolean = false,
    val basePatchYield: Double = 8.8
)

data class RoutineEval(
    val def: RoutineDef,
    val grossOutGp: Long,
    val inputCostGp: Long,
    val geTaxGp: Long,
    val netProfitGp: Long,
    val gpPerActiveMin: Long,
    val gpPerHour: Long,
    val unlocked: Boolean,
    val missingReqs: String,
    val cooldownEndMs: Long,
    val cooldownRemainingMs: Long,
    val isReady: Boolean,
    val variantLabel: String = "",
    val rateMultiplier: Double = 1.0,
    val effectiveActiveMinutes: Double = def.activeMinutes,
    val effectiveRate: Double = def.baseRate,
    val hasCustomRate: Boolean = false,
    val usesWikiFallback: Boolean = false,
    val mmgMethodId: String? = null
)

data class HerbRankEntry(
    val id: String,
    val herbName: String,
    val farmingReq: Int,
    val netProfitGp: Long,
    val gpPerMin: Long,
    val unlocked: Boolean,
    val rateMultiplier: Double = 1.0
)

data class FlipCandidateDef(
    val id: Int,
    val name: String,
    val category: String,
    val buyLimit: Int,
    val members: Boolean,
    val fallbackBuy: Long,
    val fallbackSell: Long,
    val fallbackVol24h: Long
)

data class FlipCandidateEval(
    val def: FlipCandidateDef,
    val buyPrice: Long,
    val sellPrice: Long,
    val taxPerUnit: Long,
    val netProfitPerUnit: Long,
    val maxQtyByCapital: Int,
    val suggestedQty: Int,
    val profitPerLimit: Long,
    val roiPct: Double,
    val vol24h: Long,
    val safetyScore: Int,
    val isSafe: Boolean,
    val isTaxExempt: Boolean,
    val verdict: String,
    val reasons: List<String>
)

data class BondTimingAnalysis(
    val instantBuy: Long,
    val instantSell: Long,
    val midPrice: Long,
    val avg24h: Long,
    val rangeLow: Long,
    val rangeHigh: Long,
    val percentile: Double,
    val rsi14: Double,
    val modifiedZScore: Double,
    val trendSlopePct: Double,
    val fairLow: Long,
    val fairHigh: Long,
    val isAnomaly: Boolean,
    val verdict: String,
    val advice: String,
    val scoreTone: Int,
    val points: List<Double>,
    val anomalyIndices: Set<Int>
)

data class WellnessSettings(
    val dailyCapMinutes: Int = 20,
    val restDaysPerWeek: Int = 2,
    val wakeStartMinutes: Int = 8 * 60,
    val wakeEndMinutes: Int = 22 * 60 + 30,
    val focusBlockEnabled: Boolean = false,
    val focusStartMinutes: Int = 9 * 60,
    val focusEndMinutes: Int = 17 * 60,
    val quietNotifications: Boolean = true,
    val eyeBreakTips: Boolean = true
)

data class ActiveTimerSession(
    val routineId: String,
    val title: String,
    val startedAtWallMs: Long,
    val durationMs: Long,
    val estimatedGp: Long,
    val cooldownHours: Double = 0.0
) {
    fun remainingMs(nowMs: Long): Long = (startedAtWallMs + durationMs - nowMs).coerceAtLeast(0L)
    fun elapsedMinutes(nowMs: Long): Double = ((nowMs - startedAtWallMs).coerceAtLeast(0L)) / 60_000.0
    fun progress(nowMs: Long): Float {
        if (durationMs <= 0L) return 1f
        return ((nowMs - startedAtWallMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

data class LedgerEntry(
    val id: Long,
    val timestampMs: Long,
    val label: String,
    val gp: Long,
    val minutes: Double,
    val isPassive: Boolean
)

data class DailyStats(
    val dateKey: String,
    val loggedGp: Long = 0L,
    val loggedPassiveGp: Long = 0L,
    val loggedMinutes: Double = 0.0,
    val completedRoutineIds: List<String> = emptyList(),
    val breaksTaken: Int = 0
)

data class BondState(
    val varrockDiary: DiaryTier = DiaryTier.MEDIUM,
    val herbPatches: Int = 7,
    val miscellaniaUnlocked: Boolean = true,
    val nmzHerbBoxesUnlocked: Boolean = false,
    val vaultGp: Long = 0L,
    val membershipDaysLeft: Int = 10,
    val bondsFunded: Int = 0,
    val passiveFlipGpPerDay: Long = 200_000L,
    val flipCapitalGp: Long = 5_000_000L,
    val bondBuyAlertGp: Long = 0L,
    val balancedStreakDays: Int = 0,
    val lastBalancedDateKey: String = "",
    val includeHourlyInPlan: Boolean = true,
    val maxAutoPlanEffort: EffortLevel = EffortLevel.MODERATE,
    val wellness: WellnessSettings = WellnessSettings(),
    val limitResetsMs: Map<Int, Long> = emptyMap(),
    val methodRateMultipliers: Map<String, Double> = emptyMap(),
    val methodDurationOverrides: Map<String, Double> = emptyMap()
)

data class DailyPlan(
    val bondPrice: Long,
    val rawDailyTargetGp: Long,
    val adjustedDailyTargetGp: Long,
    val activeDaysPerBond: Int,
    val passiveContributionGp: Long,
    val activeNeededGp: Long,
    val remainingTodayGp: Long,
    val loggedTodayGp: Long,
    val loggedTodayMinutes: Double,
    val dailyCapMinutes: Int,
    val remainingMinutes: Double,
    val suggestedRuns: List<RoutineEval>,
    val suggestedMinutes: Double,
    val suggestedGp: Long,
    val isTargetMet: Boolean,
    val isTimeCapReached: Boolean,
    val runwayDays: Double,
    val surplusOrDeficitGp: Long,
    val headline: String,
    val guidance: String
)

data class UnlockHint(
    val routineTitle: String,
    val skill: Skill,
    val levelsNeeded: Int,
    val targetLevel: Int,
    val estimatedGpPerRun: Long
)

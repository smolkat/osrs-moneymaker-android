package com.smolkat.osrsmoneymaker.data

import android.content.Context
import com.smolkat.osrsmoneymaker.core.EffortLevel
import com.smolkat.osrsmoneymaker.core.GuideKind
import com.smolkat.osrsmoneymaker.core.ItemFlow
import com.smolkat.osrsmoneymaker.core.MethodCategory
import com.smolkat.osrsmoneymaker.core.MoneyMethod
import com.smolkat.osrsmoneymaker.core.Skill
import com.smolkat.osrsmoneymaker.core.SkillReq
import com.smolkat.osrsmoneymaker.core.XpGain
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

object MmgRepository {
    private const val ASSET_NAME = "mmg_data.json.gz"

    fun loadFromAssets(context: Context): List<MoneyMethod> {
        val jsonText = context.assets.open(ASSET_NAME).use { raw ->
            GZIPInputStream(raw).use { gz ->
                BufferedReader(InputStreamReader(gz, Charsets.UTF_8)).readText()
            }
        }
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("methods") ?: return emptyList()
        val result = ArrayList<MoneyMethod>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            result.add(parseMethod(obj))
        }
        return result
    }

    private fun parseMethod(o: JSONObject): MoneyMethod {
        val skillsArr = o.optJSONArray("sk")
        val skills = mutableListOf<SkillReq>()
        if (skillsArr != null) {
            for (i in 0 until skillsArr.length()) {
                val sObj = skillsArr.optJSONObject(i) ?: continue
                val sk = Skill.fromName(sObj.optString("s")) ?: continue
                val lvl = sObj.optInt("l", 1).coerceIn(1, 99)
                skills.add(
                    SkillReq(
                        skill = sk,
                        level = lvl,
                        recommended = sObj.optInt("r", 0) == 1,
                        isOr = sObj.optInt("o", 0) == 1
                    )
                )
            }
        }

        val xpArr = o.optJSONArray("xp")
        val xpRates = mutableListOf<XpGain>()
        if (xpArr != null) {
            for (i in 0 until xpArr.length()) {
                val xObj = xpArr.optJSONObject(i) ?: continue
                val sk = Skill.fromName(xObj.optString("s")) ?: continue
                val v = xObj.optDouble("x", 0.0)
                if (v > 0.0) xpRates.add(XpGain(sk, v))
            }
        }

        val inputs = parseFlows(o.optJSONArray("in"))
        val outputs = parseFlows(o.optJSONArray("out"))
        val skillCats = skills.filter { !it.recommended }.map { it.skill }.distinct()

        return MoneyMethod(
            id = o.optString("id"),
            title = o.optString("t"),
            wikiTitle = o.optString("wt"),
            kind = GuideKind.fromString(o.optString("k")),
            category = MethodCategory.fromString(o.optString("c")),
            skillCategories = skillCats,
            members = o.optInt("m", 1) == 1,
            ironman = o.optInt("im", 0) == 1,
            risky = o.optInt("rk", 0) == 1,
            obsolete = o.optInt("ob", 0) == 1,
            effort = EffortLevel.fromString(o.optString("ef")),
            kph = o.optDouble("kph", 1.0).let { if (it > 0.0) it else 1.0 },
            kphName = o.optString("kn", "Actions/hr"),
            isPerKill = o.optInt("pk", 0) == 1,
            activityMinutes = o.optDouble("am", 0.0),
            recurrenceHours = o.optDouble("rh", 0.0),
            wikiProfit = o.optLong("wp", 0L),
            location = o.optString("loc", ""),
            skills = skills,
            quests = parseStringArray(o.optJSONArray("q")),
            items = parseStringArray(o.optJSONArray("it")),
            other = parseStringArray(o.optJSONArray("ot")),
            xpRates = xpRates,
            inputs = inputs,
            outputs = outputs,
            details = o.optString("d", "")
        )
    }

    private fun parseFlows(arr: JSONArray?): List<ItemFlow> {
        if (arr == null) return emptyList()
        val list = ArrayList<ItemFlow>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                ItemFlow(
                    itemId = o.optInt("id", 0),
                    name = o.optString("n"),
                    qty = o.optDouble("q", 0.0),
                    perKill = o.optInt("pk", 0) == 1,
                    fallbackUnitPrice = o.optLong("p", 0L),
                    taxExempt = o.optInt("ex", 0) == 1
                )
            )
        }
        return list
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }
}

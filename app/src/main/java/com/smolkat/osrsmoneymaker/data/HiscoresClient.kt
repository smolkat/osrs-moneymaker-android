package com.smolkat.osrsmoneymaker.data

import com.smolkat.osrsmoneymaker.core.Skill
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object HiscoresClient {
    private const val BASE_URL = "https://secure.runescape.com/m=hiscore_oldschool/index_lite.json?player="
    private const val USER_AGENT = "OSRS-MoneyMaker-Android/1.0"

    fun fetchPlayerLevels(rawRsn: String): Map<Skill, Int> {
        val rsn = rawRsn.trim()
        if (rsn.isEmpty()) throw IllegalArgumentException("Enter a RuneScape username")
        val encoded = URLEncoder.encode(rsn, "UTF-8")
        val conn = (URL("$BASE_URL$encoded").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code == 404) {
                throw IllegalStateException("Player \"$rsn\" was not found on OSRS Hiscores")
            }
            if (code !in 200..299) {
                throw IllegalStateException("Hiscores returned HTTP $code")
            }
            val body = conn.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            }
            val arr = JSONObject(body).optJSONArray("skills")
                ?: throw IllegalStateException("Unexpected Hiscores response")
            val levels = HashMap<Skill, Int>(Skill.entries.size)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val sk = Skill.fromName(obj.optString("name")) ?: continue
                val lvl = obj.optInt("level", 1).coerceIn(1, 99)
                levels[sk] = lvl
            }
            return levels
        } finally {
            conn.disconnect()
        }
    }
}

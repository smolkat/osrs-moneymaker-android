package com.smolkat.osrsmoneymaker.data

import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object LivePriceClient {
    private const val LATEST_URL = "https://prices.runescape.wiki/api/v1/osrs/latest"
    private const val AVG_1H_URL = "https://prices.runescape.wiki/api/v1/osrs/1h"
    private const val USER_AGENT = "OSRS-MoneyMaker-Android/1.0 (https://github.com/smolkat/osrs-moneymaker-android)"

    data class PriceSnapshot(
        val latest: Map<Int, ItemPriceQuote>,
        val avg1h: Map<Int, ItemPriceQuote>,
        val fetchedAtMillis: Long,
        val rawLatestJson: String,
        val rawAvg1hJson: String
    )

    fun fetchLive(): PriceSnapshot {
        val rawLatest = httpGet(LATEST_URL)
        val raw1h = try {
            httpGet(AVG_1H_URL)
        } catch (_: Exception) {
            ""
        }
        val latest = parseLatest(rawLatest)
        val avg1h = if (raw1h.isNotEmpty()) parseAvg1h(raw1h) else emptyMap()
        return PriceSnapshot(
            latest = latest,
            avg1h = avg1h,
            fetchedAtMillis = System.currentTimeMillis(),
            rawLatestJson = rawLatest,
            rawAvg1hJson = raw1h
        )
    }

    fun parseLatest(rawJson: String): Map<Int, ItemPriceQuote> {
        if (rawJson.isBlank()) return emptyMap()
        val data = JSONObject(rawJson).optJSONObject("data") ?: return emptyMap()
        val map = HashMap<Int, ItemPriceQuote>(data.length())
        val keys = data.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toIntOrNull() ?: continue
            val obj = data.optJSONObject(k) ?: continue
            val hi = if (obj.isNull("high")) 0L else obj.optLong("high", 0L)
            val lo = if (obj.isNull("low")) 0L else obj.optLong("low", 0L)
            val hiT = if (obj.isNull("highTime")) 0L else obj.optLong("highTime", 0L)
            val loT = if (obj.isNull("lowTime")) 0L else obj.optLong("lowTime", 0L)
            if (hi > 0L || lo > 0L) {
                map[id] = ItemPriceQuote(high = hi, low = lo, highTime = hiT, lowTime = loT)
            }
        }
        return map
    }

    fun parseAvg1h(rawJson: String): Map<Int, ItemPriceQuote> {
        if (rawJson.isBlank()) return emptyMap()
        val data = JSONObject(rawJson).optJSONObject("data") ?: return emptyMap()
        val map = HashMap<Int, ItemPriceQuote>(data.length())
        val keys = data.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toIntOrNull() ?: continue
            val obj = data.optJSONObject(k) ?: continue
            val hi = if (obj.isNull("avgHighPrice")) 0L else obj.optLong("avgHighPrice", 0L)
            val lo = if (obj.isNull("avgLowPrice")) 0L else obj.optLong("avgLowPrice", 0L)
            if (hi > 0L || lo > 0L) {
                map[id] = ItemPriceQuote(high = hi, low = lo)
            }
        }
        return map
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Prices API returned HTTP $code")
            }
            return conn.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            }
        } finally {
            conn.disconnect()
        }
    }
}

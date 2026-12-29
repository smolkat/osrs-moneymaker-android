package com.smolkat.osrsmoneymaker.data

import com.smolkat.osrsmoneymaker.core.ItemPriceQuote
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.PricePoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object LivePriceClient {
    private const val BASE_URL = "https://prices.runescape.wiki/api/v1/osrs"
    private const val USER_AGENT = "OSRS-MoneyMaker-Android/2.0 (https://github.com/smolkat/osrs-moneymaker-android)"

    data class PriceSnapshot(
        val latest: Map<Int, ItemPriceQuote>,
        val avg1h: Map<Int, ItemPriceQuote>,
        val bondHistory6h: List<PricePoint>,
        val fetchedAtMillis: Long,
        val rawLatestJson: String,
        val rawAvg1hJson: String,
        val rawAvg6hJson: String,
        val rawAvg24hJson: String,
        val rawBondHistoryJson: String
    )

    fun fetchLive(): PriceSnapshot {
        val rawLatest = httpGet("$BASE_URL/latest")
        val raw1h = runCatching { httpGet("$BASE_URL/1h") }.getOrDefault("")
        val raw6h = runCatching { httpGet("$BASE_URL/6h") }.getOrDefault("")
        val raw24h = runCatching { httpGet("$BASE_URL/24h") }.getOrDefault("")
        val rawBondTs = runCatching {
            httpGet("$BASE_URL/timeseries?timestep=6h&id=${OsrsMath.BOND_ITEM_ID}")
        }.getOrDefault("")

        val avg1h = if (raw1h.isNotEmpty()) parseAvg1h(raw1h) else emptyMap()
        val latest = parseLatestMerged(rawLatest, raw1h, raw6h, raw24h)
        val bondHistory = if (rawBondTs.isNotEmpty()) parseTimeseries(rawBondTs, 120) else emptyList()

        return PriceSnapshot(
            latest = latest,
            avg1h = avg1h,
            bondHistory6h = bondHistory,
            fetchedAtMillis = System.currentTimeMillis(),
            rawLatestJson = rawLatest,
            rawAvg1hJson = raw1h,
            rawAvg6hJson = raw6h,
            rawAvg24hJson = raw24h,
            rawBondHistoryJson = rawBondTs
        )
    }

    fun parseLatest(rawJson: String): Map<Int, ItemPriceQuote> =
        parseLatestMerged(rawJson, "", "", "")

    fun parseLatestMerged(
        rawLatest: String,
        raw1h: String,
        raw6h: String,
        raw24h: String
    ): Map<Int, ItemPriceQuote> {
        if (rawLatest.isBlank() && raw24h.isBlank()) return emptyMap()
        val latestData = runCatching {
            if (rawLatest.isNotBlank()) JSONObject(rawLatest).optJSONObject("data") else null
        }.getOrNull() ?: JSONObject()
        val h1Data = runCatching {
            if (raw1h.isNotBlank()) JSONObject(raw1h).optJSONObject("data") else null
        }.getOrNull()
        val h6Data = runCatching {
            if (raw6h.isNotBlank()) JSONObject(raw6h).optJSONObject("data") else null
        }.getOrNull()
        val h24Data = runCatching {
            if (raw24h.isNotBlank()) JSONObject(raw24h).optJSONObject("data") else null
        }.getOrNull()

        val map = HashMap<Int, ItemPriceQuote>(latestData.length().coerceAtLeast(64))
        val keys = latestData.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toIntOrNull() ?: continue
            val obj = latestData.optJSONObject(k) ?: continue
            val hi = optPos(obj, "high")
            val lo = optPos(obj, "low")
            val hiT = optPos(obj, "highTime")
            val loT = optPos(obj, "lowTime")
            val v1 = h1Data?.optJSONObject(k)
            val v6 = h6Data?.optJSONObject(k)
            val v24 = h24Data?.optJSONObject(k)
            val a6h = optPos(v6, "avgHighPrice")
            val a6l = optPos(v6, "avgLowPrice")
            val a24h = optPos(v24, "avgHighPrice")
            val a24l = optPos(v24, "avgLowPrice")
            if (hi > 0L || lo > 0L || a24h > 0L || a24l > 0L) {
                map[id] = ItemPriceQuote(
                    high = hi,
                    low = lo,
                    highTime = hiT,
                    lowTime = loT,
                    avg6hHigh = a6h,
                    avg6hLow = a6l,
                    avg24hHigh = a24h,
                    avg24hLow = a24l,
                    vol1hHigh = optPos(v1, "highPriceVolume"),
                    vol1hLow = optPos(v1, "lowPriceVolume"),
                    vol24hHigh = optPos(v24, "highPriceVolume"),
                    vol24hLow = optPos(v24, "lowPriceVolume")
                )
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
            val hi = optPos(obj, "avgHighPrice")
            val lo = optPos(obj, "avgLowPrice")
            if (hi > 0L || lo > 0L) {
                map[id] = ItemPriceQuote(
                    high = hi,
                    low = lo,
                    vol1hHigh = optPos(obj, "highPriceVolume"),
                    vol1hLow = optPos(obj, "lowPriceVolume")
                )
            }
        }
        return map
    }

    fun parseTimeseries(rawJson: String, maxPoints: Int): List<PricePoint> {
        if (rawJson.isBlank()) return emptyList()
        val arr = JSONObject(rawJson).optJSONArray("data") ?: JSONArray()
        val start = (arr.length() - maxPoints).coerceAtLeast(0)
        val out = ArrayList<PricePoint>((arr.length() - start).coerceAtLeast(0))
        for (i in start until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("timestamp", 0L)
            if (ts <= 0L) continue
            val lo = optPos(o, "avgLowPrice").takeIf { it > 0L }
            val hi = optPos(o, "avgHighPrice").takeIf { it > 0L }
            val vl = optPos(o, "lowPriceVolume")
            val vh = optPos(o, "highPriceVolume")
            out.add(PricePoint(ts, lo, hi, vl, vh))
        }
        return out
    }

    private fun optPos(obj: JSONObject?, key: String): Long {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return 0L
        return obj.optLong(key, 0L).coerceAtLeast(0L)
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
            return BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder(65536)
                val buf = CharArray(8192)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
        } finally {
            conn.disconnect()
        }
    }
}

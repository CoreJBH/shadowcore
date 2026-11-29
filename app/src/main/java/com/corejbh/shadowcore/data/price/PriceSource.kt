package com.corejbh.shadowcore.data.price

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.PriceQuote
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.security.NetworkTransport
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * XMR/USD from CoinGecko, cached for a minute. Off means off: when the PRIVACY
 * switch is disabled the screen hides the card and no request is made. A failed
 * refresh keeps the last quote and marks it stale rather than showing a number
 * that looks current.
 */
class PriceSource(
    private val transport: NetworkTransport,
    private val log: LocalLog,
) {
    private var cached: PriceQuote = PriceQuote.EMPTY
    private var fetchedAt = 0L

    suspend fun quote(settings: AppSettings): PriceQuote? {
        if (!settings.priceEnabled) return null
        val now = System.currentTimeMillis()
        if (cached.usd > 0 && now - fetchedAt < CACHE_MS) return cached
        return withContext(Dispatchers.IO) {
            val fresh = runCatching { fetch(settings) }.getOrElse { error ->
                if (error is IOException) log.warn("price", "quote failed: ${error.message}") else log.warn("price", "quote failed")
                null
            }
            if (fresh != null) {
                cached = fresh
                fetchedAt = now
                fresh
            } else {
                cached.takeIf { it.usd > 0 }?.copy(stale = true)
            }
        }
    }

    private fun fetch(settings: AppSettings): PriceQuote? {
        val client = transport.client(if (settings.transport == TransportKind.TOR) TransportKind.TOR else TransportKind.DIRECT)
            .newBuilder()
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
        val simple = get(client, "$BASE/simple/price?ids=monero&vs_currencies=usd&include_24hr_change=true&include_market_cap=true&include_24hr_vol=true")
            ?: return null
        val monero = simple.optJSONObject("monero") ?: return null
        val usd = monero.optDouble("usd", 0.0)
        if (usd <= 0) return null

        val series = runCatching {
            val chart = get(client, "$BASE/market_chart?vs_currency=usd&days=1&interval=hourly") ?: return@runCatching emptyList()
            val prices = chart.optJSONArray("prices") ?: return@runCatching emptyList()
            val values = ArrayList<Double>(prices.length())
            for (index in 0 until prices.length()) {
                val point = prices.optJSONArray(index) ?: continue
                values += point.optDouble(1, 0.0)
            }
            values.filter { it > 0 }.let { list ->
                if (list.size <= 72) list else list.filterIndexed { index, _ -> index % (list.size / 60).coerceAtLeast(1) == 0 }
            }
        }.getOrDefault(emptyList())

        return PriceQuote(
            usd = usd,
            change24hPercent = monero.optDouble("usd_24h_change", Double.NaN).takeIf { it.isFinite() },
            volumeUsd = monero.optDouble("usd_24h_vol", Double.NaN).takeIf { it.isFinite() },
            marketCapUsd = monero.optDouble("usd_market_cap", Double.NaN).takeIf { it.isFinite() },
            series = series,
            fetchedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun get(client: OkHttpClient, url: String): JSONObject? {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            return runCatching { JSONObject(body) }.getOrNull()
        }
    }

    private companion object {
        const val BASE = "https://api.coingecko.com/api/v3"
        const val CACHE_MS = 60_000L
    }
}

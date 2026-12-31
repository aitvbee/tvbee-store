package com.xingxuan.tv.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class AppDownloadStats(
    val total: Long = 0L,
    val recent7d: Long = 0L,
)

/**
 * Fetches aggregated per-app download counters from TVBee Store's static CDN export
 * (`https://store.tvbee.im/stats/counts.json`, failover `https://store.tvbee.net/stats/counts.json`),
 * caches the latest snapshot locally, and applies optimistic local +1 increments (deduped per UTC day,
 * matching server 24h dedup rules) so users see immediate feedback after downloading an app.
 */
class StoreStatsRepository(
    context: Context,
    private val http: OkHttpClient,
) {
    private val cacheFile = File(context.filesDir, "stats-counts.json")
    private val prefs = context.getSharedPreferences("store_stats_local", Context.MODE_PRIVATE)

    private val _counts = MutableStateFlow<Map<String, AppDownloadStats>>(loadCache())
    val counts: StateFlow<Map<String, AppDownloadStats>> = _counts.asStateFlow()

    /** Track local optimistic bumps made during this session so a CDN 60s cached fetch doesn't roll them back. */
    private val optimisticFloor = HashMap<String, AppDownloadStats>()

    private fun loadCache(): Map<String, AppDownloadStats> = runCatching {
        if (!cacheFile.exists()) return emptyMap()
        parseCounts(cacheFile.readText())
    }.getOrElse { emptyMap() }

    suspend fun fetchRemote() = withContext(Dispatchers.IO) {
        val loopback = DebugProps.loopback("debug.xingxuan.stats_api")
        val urls = if (loopback != null) {
            listOf("$loopback/stats/counts.json")
        } else {
            StoreEndpoints.orderedApiBases().map { "$it/stats/counts.json" }
        }
        val cc = CacheControl.Builder().maxAge(30, TimeUnit.SECONDS).build()
        for (url in urls) {
            try {
                val body = http.newCall(Request.Builder().url(url).cacheControl(cc).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                    r.body.string()
                }
                val parsed = parseCounts(body)
                if (loopback == null) StoreEndpoints.recordApiSuccess(url)
                cacheFile.writeText(body)
                _counts.value = mergeOptimistic(parsed)
                return@withContext
            } catch (e: Exception) {
                if (loopback == null) StoreEndpoints.recordApiFailure(url)
                Log.w(TAG, "fetchRemote $url: ${e.message}")
            }
        }
    }

    /** Immediately reflect a completed download on this device (max +1 per app per UTC day, aligned with server). */
    fun recordLocalDownload(appId: String) {
        if (appId.isBlank() || appId == SelfUpdater.SELF_ID) return
        val today = utcDay()
        val key = "dl.$appId"
        if (prefs.getString(key, null) == today) return
        prefs.edit { putString(key, today) }
        _counts.update { cur ->
            val prev = cur[appId] ?: AppDownloadStats()
            val next = AppDownloadStats(total = prev.total + 1L, recent7d = prev.recent7d + 1L)
            synchronized(optimisticFloor) { optimisticFloor[appId] = next }
            cur + (appId to next)
        }
    }

    private fun mergeOptimistic(remote: Map<String, AppDownloadStats>): Map<String, AppDownloadStats> {
        val floors = synchronized(optimisticFloor) {
            if (optimisticFloor.isEmpty()) return remote
            optimisticFloor.toMap()
        }
        val merged = remote.toMutableMap()
        for ((id, floor) in floors) {
            val r = merged[id]
            if (r == null || r.total < floor.total || r.recent7d < floor.recent7d) {
                merged[id] = AppDownloadStats(
                    total = maxOf(r?.total ?: 0L, floor.total),
                    recent7d = maxOf(r?.recent7d ?: 0L, floor.recent7d),
                )
            }
        }
        return merged
    }

    private fun parseCounts(raw: String): Map<String, AppDownloadStats> {
        val root = JSONObject(raw)
        val obj = root.optJSONObject("counts") ?: throw IllegalStateException("missing counts object")
        val out = HashMap<String, AppDownloadStats>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val arr = obj.optJSONArray(id) ?: continue
            if (arr.length() >= 2) {
                out[id] = AppDownloadStats(
                    total = arr.optLong(0, 0L).coerceAtLeast(0L),
                    recent7d = arr.optLong(1, 0L).coerceAtLeast(0L),
                )
            }
        }
        return out
    }

    private fun utcDay(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    companion object {
        private const val TAG = "StoreStatsRepo"
    }
}

fun formatDownloads(count: Long): String {
    if (count <= 0L) return "0"
    val lang = AppLocale.activeLang
    fun compact(thousands: String, millions: String): String {
        if (count < 1_000L) return count.toString()
        val inMillions = count >= 1_000_000L
        val value = count / if (inMillions) 1_000_000.0 else 1_000.0
        val number = String.format(lang.locale, "%.1f", value).removeSuffix(".0").removeSuffix(",0")
        return number + if (inMillions) millions else thousands
    }
    return when (lang) {
        AppLang.EN, AppLang.FR -> compact("K", "M")
        AppLang.ES -> compact(" mil", " M")
        AppLang.DE -> compact(" Tsd.", " Mio.")
        AppLang.PT -> compact(" mil", " mi")
        AppLang.RU -> compact(" тыс.", " млн")
        AppLang.KO -> when {
            count < 10_000L -> String.format(Locale.US, "%,d", count)
            count < 100_000_000L -> "${String.format(Locale.US, "%.1f", count / 10_000.0).removeSuffix(".0")}만"
            else -> "${String.format(Locale.US, "%.1f", count / 100_000_000.0).removeSuffix(".0")}억"
        }
        AppLang.JA -> when {
            count < 10_000L -> String.format(Locale.US, "%,d", count)
            count < 100_000_000L -> "${String.format(Locale.US, "%.1f", count / 10_000.0).removeSuffix(".0")}万"
            else -> "${String.format(Locale.US, "%.1f", count / 100_000_000.0).removeSuffix(".0")}億"
        }
        AppLang.ZH_TW -> when {
            count < 10_000L -> String.format(Locale.US, "%,d", count)
            count < 100_000_000L -> "${String.format(Locale.US, "%.1f", count / 10_000.0).removeSuffix(".0")}萬"
            else -> "${String.format(Locale.US, "%.1f", count / 100_000_000.0).removeSuffix(".0")}億"
        }
        AppLang.ZH_CN -> when {
            count < 10_000L -> String.format(Locale.US, "%,d", count)
            count < 100_000_000L -> "${String.format(Locale.US, "%.1f", count / 10_000.0).removeSuffix(".0")}万"
            else -> "${String.format(Locale.US, "%.1f", count / 100_000_000.0).removeSuffix(".0")}亿"
        }
    }
}

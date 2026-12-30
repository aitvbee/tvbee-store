package com.xingxuan.tv.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.xingxuan.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * TVBee市场's own self-update channel, served exclusively from TVBee's own HTTPS CDN ([STORE_BASE]).
 *
 * Fetches signed `update/latest.json` (ECDSA P-256 verified via [SignedJson]) on launch; unchanged copies return 304.
 * When the release's tag (vX.Y.Z) is newer than this build's versionName, [entry] holds an [AppEntry] for ourselves,
 * so InstallManager downloads, SHA-256 verifies, and installs it through the system installer.
 */
class SelfUpdater(context: Context, private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val prefs = context.getSharedPreferences("self_update", Context.MODE_PRIVATE)

    private val _entry = MutableStateFlow(loadSaved())
    /** Non-null while a newer TVBee市场 release is available. */
    val entry: StateFlow<AppEntry?> = _entry.asStateFlow()

    private fun loadSaved(): AppEntry? =
        runCatching { prefs.getString("entry", null)?.let { json.decodeFromString(AppEntry.serializer(), it) } }.getOrNull()
            ?.takeIf { prefs.getString("source", SOURCE_PROD) == source() && isNewer(it.release.tag, BuildConfig.VERSION_NAME) }

    /** True once per release: whether to tell the user about [e] (the update popup on launch). */
    fun announceOnce(e: AppEntry): Boolean {
        if (prefs.getString("announced", null) == e.release.tag) return false
        prefs.edit { putString("announced", e.release.tag) }
        return true
    }

    /** Check latest.json from TVBee server (or local loopback mock). Never throws. */
    suspend fun check(force: Boolean = false) = withContext(Dispatchers.IO) {
        val source = source()
        fetchLatestJson()
            ?.onSuccess { rel ->
                val next = rel?.takeIf { isNewer(it.tag, BuildConfig.VERSION_NAME) }?.let(::entryFor)
                _entry.value = next
                prefs.edit {
                    putString("source", source)
                    if (next == null) remove("entry") else putString("entry", json.encodeToString(AppEntry.serializer(), next))
                }
            }
            ?.onFailure { Log.w(TAG, "check failed: $it") }
    }

    @Serializable
    private class LatestJson(
        val tag: String,
        val name: String = "",
        val publishedAt: String = "",
        val url: String = "",
        val body: String = "",
        val assets: List<Asset> = emptyList(),
    ) {
        @Serializable
        class Asset(val name: String, val size: Long, val url: String, val sha256: String = "")
    }

    private sealed interface FetchOutcome {
        data class Found(val release: Release) : FetchOutcome
        data object NotFound : FetchOutcome
        data class Error(val error: Exception) : FetchOutcome
    }

    private fun fetchOne(url: String, loopbackPrefix: String?, fresh: CacheControl): FetchOutcome {
        return try {
            val body = http.newCall(Request.Builder().url(url).cacheControl(fresh).build()).execute().use { r ->
                if (r.code == 404) return FetchOutcome.NotFound
                if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                SignedJson.open(r.body.bytes())
            }
            val l = json.decodeFromString(LatestJson.serializer(), body)
            val validAssets = if (loopbackPrefix != null) {
                l.assets.all { it.url.startsWith(loopbackPrefix) }
            } else {
                l.assets.all { StoreEndpoints.isAllowedSelfUpdateAsset(it.url) }
            }
            require(validAssets) { "asset outside trusted TVBee store hosts" }
            val rel = toRelease(l.tag, l.name, l.publishedAt, l.url, l.body, l.assets.map { ApkAsset(it.name, it.size, it.url, it.sha256) })
                ?: throw IllegalStateException("no APK in latest.json")
            FetchOutcome.Found(rel)
        } catch (e: Exception) {
            Log.w(TAG, "$url: $e")
            FetchOutcome.Error(e)
        }
    }

    private fun fetchLatestJson(): Result<Release?>? {
        val loopback = DebugProps.loopback("debug.xingxuan.self_json")
        val fresh = CacheControl.Builder().maxAge(0, TimeUnit.SECONDS).build()
        if (loopback != null) {
            val loopbackPrefix = loopback.substringBeforeLast('/') + "/"
            return when (val r = fetchOne(loopback, loopbackPrefix, fresh)) {
                is FetchOutcome.Found -> Result.success(r.release)
                is FetchOutcome.NotFound -> Result.success(null)
                is FetchOutcome.Error -> null
            }
        }
        val bases = StoreEndpoints.orderedApiBases()
        var legacyMissingCount = 0
        var hadNon404Error = false
        // Per-base traversal: try latest-v2.json first on each host; only fall back to legacy latest.json
        // on the SAME host when latest-v2.json returns 404. Transport/5xx/verify failures skip straight
        // to the next healthy host instead of hitting a broken host twice or stalling on a dead tertiary.
        for (base in bases) {
            when (val v2 = fetchOne("$base/$LATEST_V2_PATH", null, fresh)) {
                is FetchOutcome.Found -> {
                    StoreEndpoints.recordApiSuccess(base)
                    return Result.success(v2.release)
                }
                is FetchOutcome.NotFound -> {
                    when (val legacy = fetchOne("$base/$LATEST_PATH", null, fresh)) {
                        is FetchOutcome.Found -> {
                            StoreEndpoints.recordApiSuccess(base)
                            return Result.success(legacy.release)
                        }
                        is FetchOutcome.NotFound -> legacyMissingCount++
                        is FetchOutcome.Error -> {
                            hadNon404Error = true
                            StoreEndpoints.recordApiFailure(base)
                        }
                    }
                }
                is FetchOutcome.Error -> {
                    hadNon404Error = true
                    StoreEndpoints.recordApiFailure(base)
                }
            }
        }
        // Only clear cached update when every trusted mirror confirmed 404 with zero transport/verify errors.
        return if (!hadNon404Error && legacyMissingCount >= bases.size) Result.success(null) else null
    }

    private fun toRelease(tag: String, name: String, publishedAt: String, url: String, body: String, assets: List<ApkAsset>): Release? {
        val apks = assets.filter { it.name.endsWith(".apk") && !it.name.contains("debug", ignoreCase = true) }
            .map { it.copy(abis = Abi.fromFileName(it.name)) }
        if (apks.isEmpty()) return null
        return Release(
            tag = tag, name = name.ifEmpty { tag }, publishedAt = publishedAt, url = url,
            notes = ReleaseNotes.clean(body.lines().filterNot { it.trimStart().startsWith("#") }.joinToString("\n")),
            assets = apks,
        )
    }

    private fun entryFor(rel: Release) = AppEntry(
        id = SELF_ID, source = "store", repo = "", name = "TVBee市场", category = "tool",
        subtitle = "", description = "", packageName = BuildConfig.APPLICATION_ID,
        versionCode = BuildConfig.VERSION_CODE.toLong(), codeTag = "v${BuildConfig.VERSION_NAME}",
        release = rel, tile = "",
    )

    /** Test hook (with `adb reverse`): `adb shell setprop debug.xingxuan.self_json http://127.0.0.1:<port>/latest.json`. */
    private fun source(): String = DebugProps.loopback("debug.xingxuan.self_json") ?: SOURCE_PROD

    companion object {
        private const val TAG = "SelfUpdate"
        /** TV client 3-tier API / catalog / update failover domains (tvbee.im -> tvbee.net -> tvbcdn.com). */
        const val STORE_API_BASE = StoreEndpoints.API_PRIMARY
        const val STORE_WEB_BASE = StoreEndpoints.API_SECONDARY
        const val STORE_BACKUP_BASE = StoreEndpoints.API_TERTIARY
        const val STORE_LEGACY_BASE = StoreEndpoints.LEGACY_BASE
        val STORE_BASES = StoreEndpoints.API_BASES
        const val SELF_ID = "_self"
        const val LATEST_V2_PATH = "update/latest-v2.json"
        const val LATEST_PATH = "update/latest.json"
        private const val SOURCE_PROD = "tvbee_store"

        /** Compares dotted version numbers, ignoring a leading "v" and any "-suffix" ("v0.10.1" > "0.9"). */
        fun isNewer(tag: String, current: String): Boolean {
            fun parts(s: String) = s.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
                .split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(tag); val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}

/** `adb shell setprop` test hooks. Only loopback URLs are honoured, so nothing on a real box can be redirected. */
object DebugProps {
    fun get(name: String): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as String
    }.getOrNull().orEmpty()

    fun loopback(name: String): String? {
        val v = get(name).trimEnd('/')
        return v.takeIf { it.startsWith("http://127.0.0.1:") || it.startsWith("http://localhost:") }
    }
}

package com.xingxuan.tv.data

import android.content.Context
import android.util.Log
import com.xingxuan.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Catalog = the curated app directory (apps, texts, featured, picks, collections), served exclusively from
 * TVBee's own HTTPS CDN (`https://dl.tvbee.net/store/catalog.json`, signed with ECDSA P-256 via [SignedJson]).
 *
 * The TV client never calls `api.github.com` at runtime; all catalog refreshes and APK mirroring happen server-side.
 * Images bundled inside the APK load locally from assets; extended catalog tiles load on-demand from the same CDN.
 */
class CatalogRepository(
    private val context: Context,
    private val http: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val remoteFile = File(context.filesDir, "catalog-remote.json")
    private val remoteSourceFile = File(context.filesDir, "catalog-remote.src")
    private val mutex = Mutex()

    /** Paths the APK bundles (tiles/…, ambient/…, hero/…); anything else is loaded on-demand from CDN. */
    private val bundledImages: Set<String> by lazy {
        listOf("tiles", "ambient", "hero").flatMap { d -> context.assets.list(d).orEmpty().map { "$d/$it" } }.toSet()
    }

    private fun resolveNonBundled(c: Catalog, baseUrl: String): Catalog {
        fun img(path: String?): String? = when {
            path == null || path.isEmpty() || "://" in path || path in bundledImages -> path
            else -> baseUrl + path
        }
        return c.copy(
            apps = c.apps.map { it.copy(tile = img(it.tile) ?: "", ambient = img(it.ambient), hero = img(it.hero), codeTag = it.codeTag ?: it.release.tag) },
            featured = c.featured.map { it.copy(hero = img(it.hero)) },
        )
    }

    // Declared before _catalog: loadInitial() reads bundled.
    private val bundled: Catalog by lazy {
        val raw = context.assets.open("catalog.json").use { json.decodeFromString<Catalog>(it.readBytes().decodeToString()) }
        val base = StoreEndpoints.preferredDlBase() + "/"
        resolveNonBundled(raw, base)
    }

    private val _catalog = MutableStateFlow(loadInitial())
    val catalog: StateFlow<Catalog> = _catalog.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private fun loadInitial(): Catalog {
        val cached = runCatching {
            val src = remoteSourceFile.readText()
            src in remoteUrls() ||
                StoreEndpoints.API_BASES.any { src == "$it/catalog.json" } ||
                src == "${StoreEndpoints.LEGACY_BASE}/catalog.json"
        }.getOrDefault(false)
        val bundledAt = isoMillis(bundled.generatedAt)
        return (if (cached) runCatching { json.decodeFromString<Catalog>(remoteFile.readText()) }.getOrNull() else null)
            ?.takeIf { usable(it) && isoMillis(it.generatedAt) >= bundledAt }?.let(::withCodeTags)
            ?: bundled
    }

    private fun withCodeTags(c: Catalog) = c.copy(apps = c.apps.map { it.copy(codeTag = it.codeTag ?: it.release.tag) })

    private fun isoMillis(iso: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso)!!.time
    }.getOrDefault(0L)

    private fun usable(c: Catalog) = c.schemaVersion <= SCHEMA && c.minAppVersion <= BuildConfig.VERSION_CODE && c.apps.isNotEmpty()

    /**
     * Fetch the signed catalog from TVBee's own CDN (every launch; HTTP ETag makes unchanged responses a 304).
     * Never throws.
     */
    suspend fun fetchRemote() = withContext(Dispatchers.IO) {
        if (_refreshing.value) return@withContext
        _refreshing.value = true
        try {
            for (url in remoteUrls()) {
                val body = try {
                    val fresh = CacheControl.Builder().maxAge(0, java.util.concurrent.TimeUnit.SECONDS).build()
                    val bytes = http.newCall(Request.Builder().url(url).cacheControl(fresh).build()).execute().use { r ->
                        if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                        r.body.bytes()
                    }
                    SignedJson.open(bytes)
                } catch (e: Exception) {
                    StoreEndpoints.recordApiFailure(url)
                    Log.w(TAG, "remote catalog $url: $e"); continue
                }
                val assetBase = if (DebugProps.loopback("debug.xingxuan.catalog_url") != null) {
                    url.substringBeforeLast('/') + "/"
                } else {
                    StoreEndpoints.preferredDlBase() + "/"
                }
                val remote = runCatching { resolve(json.decodeFromString<Catalog>(body), assetBase) }
                    .onFailure { Log.w(TAG, "remote catalog $url unusable: $it") }.getOrNull()
                if (remote == null) {
                    StoreEndpoints.recordApiFailure(url)
                    continue
                }
                val floorTs = maxOf(isoMillis(bundled.generatedAt), isoMillis(_catalog.value.generatedAt))
                if (isoMillis(remote.generatedAt) < floorTs) {
                    Log.i(TAG, "remote catalog $url (${remote.generatedAt}) older than current catalog, trying next mirror")
                    continue
                }
                StoreEndpoints.recordApiSuccess(url)
                mutex.withLock {
                    runCatching {
                        val tmp = File(remoteFile.path + ".tmp")
                        tmp.writeText(json.encodeToString(Catalog.serializer(), remote))
                        if (tmp.renameTo(remoteFile)) remoteSourceFile.writeText(url) else tmp.delete()
                    }
                    _catalog.value = remote
                }
                Log.i(TAG, "remote catalog from $url: ${remote.apps.size} apps")
                return@withContext
            }
        } finally {
            _refreshing.value = false
        }
    }

    /** Refresh delegates to the signed self-hosted catalog CDN (never calls GitHub API from the TV). */
    suspend fun refresh(force: Boolean = false) {
        if (force) fetchRemote()
    }

    private fun resolve(raw: Catalog, baseUrl: String): Catalog {
        require(raw.schemaVersion <= SCHEMA) { "schemaVersion ${raw.schemaVersion} > $SCHEMA" }
        require(raw.minAppVersion <= BuildConfig.VERSION_CODE) { "needs app version ${raw.minAppVersion}" }
        require(raw.apps.isNotEmpty()) { "no apps" }
        require(raw.apps.map { it.id }.toSet().size == raw.apps.size) { "duplicate app ids" }
        val resolved = resolveNonBundled(raw, baseUrl)
        val ids = resolved.apps.map { it.id }.toSet()
        return resolved.copy(
            featured = resolved.featured.filter { it.app in ids },
            picks = resolved.picks.filter { it in ids },
            collections = resolved.collections.map { c -> c.copy(apps = c.apps.filter { it in ids }) }.filter { it.apps.isNotEmpty() },
        )
    }

    private fun remoteUrls(): List<String> {
        DebugProps.loopback("debug.xingxuan.catalog_url")?.let { return listOf(it) }
        return StoreEndpoints.orderedApiBases().map { "$it/catalog.json" }
    }

    companion object {
        private const val TAG = "Catalog"
        const val SCHEMA = 1
    }
}

object ReleaseNotes {
    private val image = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val html = Regex("<[^>]+>")
    private val url = Regex("https?://\\S+")

    fun clean(body: String?, limit: Int = 10): List<String> {
        val out = mutableListOf<String>()
        for (raw in (body ?: "").replace("\r", "").split('\n')) {
            var s = raw.trim()
            if (s.isEmpty() || s.startsWith("<!--") || s.startsWith("|") || s.startsWith("```") || s.startsWith("---")) continue
            s = s.replace(image, "").replace(link, "$1").replace(html, "")
                .replace(Regex("^#+\\s*"), "").replace(Regex("^[-*+]\\s+"), "")
                .replace("**", "").replace("__", "").replace("`", "").replace(url, "").trim()
            val low = s.lowercase()
            if (s.length < 3 || low.startsWith("full changelog") || low.startsWith("what's changed") || low.startsWith("new contributors")) continue
            out += s.take(160)
            if (out.size >= limit) break
        }
        return out
    }
}

package com.xingxuan.tv.data

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * TVBee Store multi-domain resilience registry (v2.3 — signed-CDN APK failover + dual-CDN images):
 *
 * 1. Client data / catalog / stats / update metadata & APK signed-link issuer (3-tier failover):
 *      store.tvbee.im -> store.tvbee.net -> store.tvbcdn.com
 * 2. Signed APK edge CDN pool (2-tier failover preserving `?exp=&sig=` issued by API 302):
 *      dl.tvbcdn.im/store -> dl.tvbcdn.com/store
 * 3. Unsigned static image assets (Coil):
 *      healthy DL CDNs -> healthy API bases -> tripped DL CDNs -> tripped API bases
 * 4. Legacy compatibility (<= v1.5.0):
 *      Recognizes legacy hosted prefixes (store.tvbee.net, store.tvbee.im, dl.tvbee.net/store)
 *      and routes unsigned managed APK URLs through healthy API issuers first to avoid 403s.
 */
object StoreEndpoints {
    const val API_PRIMARY = "https://store.tvbee.im"
    const val API_SECONDARY = "https://store.tvbee.net"
    const val API_TERTIARY = "https://store.tvbcdn.com"

    /** Legacy compatibility base kept for recognizing older catalog/self-update URLs & cache sources. */
    const val LEGACY_BASE = "https://dl.tvbee.net/store"

    const val DL_PRIMARY = "https://dl.tvbcdn.im/store"
    const val DL_SECONDARY = "https://dl.tvbcdn.com/store"

    val API_BASES = listOf(API_PRIMARY, API_SECONDARY, API_TERTIARY)
    val DL_BASES = listOf(DL_PRIMARY, DL_SECONDARY)

    private val ALL_MANAGED_BASES = (DL_BASES + API_BASES + listOf(LEGACY_BASE))
        .distinct()
        .sortedByDescending { it.length }

    private const val FAILURE_THRESHOLD = 2
    private const val OPEN_WINDOW_MS = 15L * 60L * 1000L

    private data class CircuitEntry(val failures: Int = 0, val openUntilMs: Long = 0L)

    private val lock = Any()
    private val apiCircuit = HashMap<String, CircuitEntry>()
    private val dlCircuit = HashMap<String, CircuitEntry>()

    private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

    fun orderedApiBases(nowMs: Long = monotonicNowMs()): List<String> =
        orderByCircuit(API_BASES, apiCircuit, nowMs)

    fun orderedDlBases(nowMs: Long = monotonicNowMs()): List<String> =
        orderByCircuit(DL_BASES, dlCircuit, nowMs)

    fun preferredDlBase(nowMs: Long = monotonicNowMs()): String =
        orderedDlBases(nowMs).first()

    fun recordApiSuccess(urlOrBase: String) {
        val b = matchBase(urlOrBase, API_BASES) ?: return
        synchronized(lock) { apiCircuit.remove(b) }
    }

    fun recordApiFailure(urlOrBase: String, nowMs: Long = monotonicNowMs()) {
        val b = matchBase(urlOrBase, API_BASES) ?: return
        synchronized(lock) { recordFailureLocked(b, apiCircuit, nowMs) }
    }

    fun recordDlSuccess(urlOrBase: String) {
        synchronized(lock) {
            matchBase(urlOrBase, DL_BASES)?.let { dlCircuit.remove(it) }
            matchBase(urlOrBase, API_BASES)?.let { apiCircuit.remove(it) }
        }
    }

    fun recordDlFailure(urlOrBase: String, nowMs: Long = monotonicNowMs()) {
        synchronized(lock) {
            matchBase(urlOrBase, DL_BASES)?.let { recordFailureLocked(it, dlCircuit, nowMs) }
            matchBase(urlOrBase, API_BASES)?.let { recordFailureLocked(it, apiCircuit, nowMs) }
        }
    }

    fun isManagedStoreUrl(url: String): Boolean = matchManagedBase(url) != null

    /** Self-update APK whitelist: accepts dual download CDNs, 3-tier API hosts, and legacy dl.tvbee.net/store. */
    fun isAllowedSelfUpdateAsset(url: String): Boolean = matchManagedBase(url) != null

    /**
     * Expands any TVBee-managed APK URL into an ordered entry chain for downloading:
     * - Unsigned managed URLs (e.g. store.tvbee.net/update/..., dl.tvbcdn.im/store/update/...):
     *   route through healthy 3-tier API issuers (`store.tvbee.im -> store.tvbee.net -> store.tvbcdn.com`)
     *   which either serve directly or emit a 302 signed CDN URL (`?exp=&sig=`) handled by [signedCdnRoutes].
     * - Pre-signed managed CDN URLs (already carrying `sig=`): try healthy dual CDNs first, then API issuers.
     * - External URLs (e.g. third-party mirrors): returned untouched.
     */
    fun apkEntryRoutes(assetUrl: String, nowMs: Long = monotonicNowMs()): List<String> {
        val matched = matchManagedBase(assetUrl) ?: return listOf(assetUrl)
        val relWithQuery = assetUrl.removePrefix("$matched/")
        val relPath = relWithQuery.substringBefore('?')
        val apiTargets = orderedApiBases(nowMs).map { "$it/$relPath" }
        val preSigned = signedCdnRoutes(assetUrl, nowMs).takeIf { "sig=" in relWithQuery }.orEmpty()
        return (preSigned + apiTargets).distinct()
    }

    /**
     * If [redirectUrl] points to one of our dual download CDNs (`dl.tvbcdn.im/store/...` or `dl.tvbcdn.com/store/...`),
     * returns the ordered dual-CDN failover list while preserving the exact relative path and query string
     * (such as `?v=...&exp=...&sig=...` which is valid across both edge CDN domains).
     * Returns null when [redirectUrl] is not on [DL_BASES].
     */
    fun signedCdnRoutes(redirectUrl: String, nowMs: Long = monotonicNowMs()): List<String>? {
        val matched = DL_BASES.firstOrNull { redirectUrl.startsWith("$it/") } ?: return null
        val relWithQuery = redirectUrl.removePrefix("$matched/")
        return orderedDlBases(nowMs).map { "$it/$relWithQuery" }.distinct()
    }

    /**
     * Expands unsigned TVBee-managed static asset URLs (e.g. remote tiles/heroes) into an ordered failover chain:
     *   healthy DL CDNs -> healthy API bases -> tripped DL CDNs -> tripped API bases
     * External URLs are returned untouched.
     */
    fun imageRoutes(assetUrl: String, nowMs: Long = monotonicNowMs()): List<String> {
        val matched = matchManagedBase(assetUrl) ?: return listOf(assetUrl)
        val rel = assetUrl.removePrefix("$matched/")
        val (healthyDl, trippedDl, healthyApi, trippedApi) = synchronized(lock) {
            val (tDl, hDl) = DL_BASES.partition { isOpenLocked(it, dlCircuit, nowMs) }
            val (tApi, hApi) = API_BASES.partition { isOpenLocked(it, apiCircuit, nowMs) }
            Quad(hDl, tDl, hApi, tApi)
        }
        val targets = (healthyDl + healthyApi + trippedDl + trippedApi).map { "$it/$rel" }
        return if (assetUrl in targets) targets.distinct() else (targets + assetUrl).distinct()
    }

    /**
     * OkHttp application interceptor for Coil remote image loading:
     * automatically routes TVBee-managed image URLs across healthy dual CDNs and API fallbacks,
     * retrying on 5xx / 403 / 404 / 408 / 429 / network errors and updating [dlCircuit]
     * (404 switches mirrors without tripping the global CDN breaker).
     */
    fun imageFailoverInterceptor(): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val origUrl = original.url.toString()
        if (!isManagedStoreUrl(origUrl)) {
            return@Interceptor chain.proceed(original)
        }
        val routes = imageRoutes(origUrl)
        var lastResponse: Response? = null
        var lastError: IOException? = null
        for (targetUrl in routes) {
            if (chain.call().isCanceled()) {
                lastResponse?.close()
                throw IOException("Canceled")
            }
            val req = if (targetUrl == origUrl) original else original.newBuilder().url(targetUrl).build()
            try {
                val resp = chain.proceed(req)
                val emptyOk = resp.isSuccessful && resp.body.contentLength() == 0L
                if ((resp.isSuccessful && !emptyOk) || resp.code == 304) {
                    lastResponse?.close()
                    recordDlSuccess(targetUrl)
                    return@Interceptor resp
                }
                val code = resp.code
                if (emptyOk || code >= 500 || code == 403 || code == 408 || code == 429) {
                    recordDlFailure(targetUrl)
                }
                lastResponse?.close()
                lastResponse = resp
            } catch (e: IOException) {
                if (chain.call().isCanceled()) {
                    lastResponse?.close()
                    throw e
                }
                recordDlFailure(targetUrl)
                lastError = e
            }
        }
        lastResponse ?: throw (lastError ?: IOException("All managed image mirrors failed for $origUrl"))
    }

    fun resetBreakers() {
        synchronized(lock) {
            apiCircuit.clear()
            dlCircuit.clear()
        }
    }

    private data class Quad(
        val healthyDl: List<String>,
        val trippedDl: List<String>,
        val healthyApi: List<String>,
        val trippedApi: List<String>,
    )

    private fun matchManagedBase(url: String): String? =
        ALL_MANAGED_BASES.firstOrNull { url.startsWith("$it/") }

    private fun matchBase(urlOrBase: String, bases: List<String>): String? =
        bases.firstOrNull { urlOrBase == it || urlOrBase.startsWith("$it/") }

    private fun isOpenLocked(base: String, map: HashMap<String, CircuitEntry>, nowMs: Long): Boolean {
        val e = map[base] ?: return false
        if (e.openUntilMs <= 0L) return false
        if (nowMs >= e.openUntilMs) {
            map.remove(base)
            return false
        }
        return true
    }

    private fun recordFailureLocked(base: String, map: HashMap<String, CircuitEntry>, nowMs: Long) {
        val prev = map[base]
        val cur = if (prev == null || (prev.openUntilMs > 0L && nowMs >= prev.openUntilMs)) CircuitEntry() else prev
        val next = cur.failures + 1
        val openUntil = if (next >= FAILURE_THRESHOLD) nowMs + OPEN_WINDOW_MS else 0L
        map[base] = CircuitEntry(next, openUntil)
    }

    private fun orderByCircuit(
        bases: List<String>,
        map: HashMap<String, CircuitEntry>,
        nowMs: Long
    ): List<String> {
        val (tripped, healthy) = synchronized(lock) {
            bases.partition { isOpenLocked(it, map, nowMs) }
        }
        return healthy + tripped
    }
}

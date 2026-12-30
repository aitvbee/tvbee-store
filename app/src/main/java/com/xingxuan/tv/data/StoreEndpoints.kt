package com.xingxuan.tv.data

/**
 * TVBee Store multi-domain resilience registry (v2.1 — monotonic circuit breaker):
 *
 * 1. Client data / catalog / stats / update metadata (3-tier failover):
 *      store.tvbee.im -> store.tvbee.net -> store.tvbcdn.com
 * 2. Client APK & large asset downloads (2-tier CDN failover + API fallback):
 *      dl.tvbcdn.im/store -> dl.tvbcdn.com/store -> (ordered API bases)
 * 3. Legacy compatibility (<= v1.5.0):
 *      Recognizes legacy hosted prefixes (store.tvbee.net, store.tvbee.im, dl.tvbee.net/store)
 *      and transparently upgrades them to the dual-CDN download pool on modern clients.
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
     * Expands any TVBee-managed APK URL into an ordered failover chain:
     *   dl.tvbcdn.im/store/<rel> -> dl.tvbcdn.com/store/<rel> -> healthy API bases/<rel>
     * External URLs (e.g. third-party mirrors) are returned untouched.
     */
    fun downloadRoutes(assetUrl: String, nowMs: Long = monotonicNowMs()): List<String> {
        val matched = matchManagedBase(assetUrl) ?: return listOf(assetUrl)
        val rel = assetUrl.removePrefix("$matched/")
        val targets = (orderedDlBases(nowMs) + orderedApiBases(nowMs)).map { "$it/$rel" }
        return if (assetUrl in targets) targets.distinct() else (targets + assetUrl).distinct()
    }

    fun resetBreakers() {
        synchronized(lock) {
            apiCircuit.clear()
            dlCircuit.clear()
        }
    }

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

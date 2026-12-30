package com.xingxuan.tv.data

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.content.edit
import com.umeng.analytics.MobclickAgent
import com.umeng.commonsdk.UMConfigure
import com.umeng.umcrash.UMCrash
import com.xingxuan.tv.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Dual-track anonymous usage analytics for TVBee市场:
 *
 *  1. 友盟+ U-App / U-APM (when [umengAvailable]): macro DAU, retention, Java/native crash & ANR monitoring.
 *  2. TVBee Store Stats (`POST https://store.tvbee.im/api/events`, failover `https://store.tvbee.net/api/events`):
 *     lightweight batched operational telemetry powering real per-app download counters (24h dedup on server),
 *     slot conversion attribution, install health diagnostics, and 0-result search gap discovery.
 *
 * Privacy-first: uses only a randomly generated per-install UUID ([deviceId]), no IMEI/MAC/Android ID or PII,
 * and both tracks stop immediately when the user turns off 「匿名统计」 in 已安装与更新.
 */
class Analytics(private val context: Context) {
    private val prefs = context.getSharedPreferences("analytics", Context.MODE_PRIVATE)
    val umengAvailable = BuildConfig.UMENG_APPKEY.isNotEmpty()
    /** Always true because TVBee Store's own lightweight anonymous stats work independently of Umeng AppKey. */
    val available = true

    private val _consent = MutableStateFlow(prefs.getBoolean(KEY_CONSENT, true))
    /** Whether statistics are on: true unless the user turned them off. */
    val consent: StateFlow<Boolean> = _consent.asStateFlow()

    /** Random anonymous installation UUID persisted locally; never tied to hardware identifiers. */
    val deviceId: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.length >= 16 } ?: run {
            val id = UUID.randomUUID().toString().replace("-", "")
            prefs.edit { putString(KEY_DEVICE_ID, id) }
            id
        }
    }

    @Volatile private var umengStarted = false
    @Volatile private var http: OkHttpClient? = null
    @Volatile private var scope: CoroutineScope? = null
    private var page: String? = null

    /** Last known operational slot (`hero`, `picks`, `chart_overall`, `search`, ...) that led to each appId. */
    private val slotByApp = ConcurrentHashMap<String, String>()

    private data class QueuedEvent(val name: String, val ts: Long, val params: Map<String, Any>)

    private val queueLock = Any()
    private val queue = ArrayDeque<QueuedEvent>()
    @Volatile private var flushJob: Job? = null
    @Volatile private var flushing = false

    /** Bind shared OkHttpClient & application CoroutineScope for batched Store Stats uploads. */
    fun bindTransport(client: OkHttpClient, appScope: CoroutineScope) {
        http = client
        scope = appScope
        if (_consent.value) scheduleFlush(FAST_FLUSH_DELAY_MS)
    }

    /** Application.onCreate: Umeng SDK pre-init, then start unless statistics were turned off. */
    fun preInit() {
        if (!umengAvailable) return
        UMConfigure.setLogEnabled(BuildConfig.DEBUG || Log.isLoggable("XingXuanUM", Log.DEBUG))
        UMConfigure.preInit(context, BuildConfig.UMENG_APPKEY, BuildConfig.UMENG_CHANNEL)
        if (_consent.value) startUmeng()
    }

    fun setConsent(granted: Boolean) {
        prefs.edit { putBoolean(KEY_CONSENT, granted) }
        _consent.value = granted
        if (!granted) {
            synchronized(queueLock) { queue.clear() }
            flushJob?.cancel()
            flushJob = null
        }
        if (!umengAvailable) return
        UMConfigure.submitPolicyGrantResult(context, granted)
        if (granted) startUmeng() else if (umengStarted) {
            MobclickAgent.disable()
            umengStarted = false
        }
    }

    private fun startUmeng() {
        if (umengStarted || !umengAvailable) return
        UMConfigure.submitPolicyGrantResult(context, true)
        UMCrash.initConfig(Bundle().apply {
            for (k in listOf(UMCrash.KEY_ENABLE_CRASH_JAVA, UMCrash.KEY_ENABLE_CRASH_NATIVE, UMCrash.KEY_ENABLE_CRASH_UNEXP, UMCrash.KEY_ENABLE_ANR))
                putBoolean(k, true)
            for (k in listOf(
                UMCrash.KEY_ENABLE_PA, UMCrash.KEY_ENABLE_LAUNCH, UMCrash.KEY_ENABLE_MEM, UMCrash.KEY_ENABLE_NET,
                UMCrash.KEY_ENABLE_H5PAGE, UMCrash.KEY_ENABLE_PAGE, UMCrash.KEY_ENABLE_POWER, UMCrash.KEY_ENABLE_FLUTTER,
                UMCrash.KEY_ENABLE_MEMLEAK, UMCrash.KEY_ENABLE_CODE_LOG,
            )) putBoolean(k, false)
        })
        UMConfigure.init(context, BuildConfig.UMENG_APPKEY, BuildConfig.UMENG_CHANNEL, UMConfigure.DEVICE_TYPE_BOX, "")
        MobclickAgent.setPageCollectionMode(MobclickAgent.PageMode.MANUAL)
        umengStarted = true
        page?.let { MobclickAgent.onPageStart(it) }
        if (DebugProps.get("debug.xingxuan.crash_test") == "1") {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ throw RuntimeException("U-APM 测试崩溃") }, 8_000)
        }
    }

    /** Remember which storefront slot opened [appId] so downstream detail/download/install events get attributed. */
    fun rememberSlot(appId: String, from: String) {
        if (appId.isBlank()) return
        slotByApp[appId] = normalizeSlot(from)
    }

    fun slotOf(appId: String): String = slotByApp[appId] ?: "direct"

    /** Emit an operational event to both 友盟+ (if active) and the TVBee Store Stats batch queue. */
    fun event(name: String, params: Map<String, Any?> = emptyMap()) {
        if (!_consent.value) return
        val clean = params.filterValues { it != null }.mapValues { (_, v) ->
            when (v) {
                is Boolean -> if (v) 1 else 0
                is Number -> v
                else -> v.toString().take(100)
            }
        }
        if (umengStarted) {
            MobclickAgent.onEventObject(context, name, clean.toMutableMap<String, Any>())
        }
        if (name in STORE_EVENTS) {
            enqueueStoreEvent(QueuedEvent(name, System.currentTimeMillis() / 1000L, clean))
        }
    }

    /** The page now on screen; [extra] is sent as a `page_view` event for Umeng manual page tracking. */
    fun screen(name: String, extra: Map<String, Any?> = emptyMap()) {
        val prev = page
        page = name
        if (!umengStarted) return
        if (prev != null) MobclickAgent.onPageEnd(prev)
        MobclickAgent.onPageStart(name)
        if (extra.isNotEmpty()) {
            val clean = (mapOf("page" to name) + extra).filterValues { it != null }.mapValues { (_, v) ->
                when (v) {
                    is Boolean -> if (v) 1 else 0
                    is Number -> v
                    else -> v.toString().take(100)
                }
            }
            MobclickAgent.onEventObject(context, "page_view", clean.toMutableMap<String, Any>())
        }
    }

    /** Activity onPause / onResume: close/reopen Umeng page and flush queued Store Stats on backgrounding. */
    fun pause() {
        if (umengStarted) page?.let { MobclickAgent.onPageEnd(it) }
        flushAsync()
    }

    fun resume() {
        if (umengStarted) page?.let { MobclickAgent.onPageStart(it) }
    }

    private fun enqueueStoreEvent(ev: QueuedEvent) {
        val size: Int
        synchronized(queueLock) {
            while (queue.size >= MAX_QUEUE_SIZE) queue.removeFirst()
            queue.addLast(ev)
            size = queue.size
        }
        when {
            size >= BATCH_TRIGGER_SIZE -> flushAsync()
            ev.name in PRIORITY_EVENTS -> scheduleFlush(FAST_FLUSH_DELAY_MS)
            else -> scheduleFlush(NORMAL_FLUSH_DELAY_MS)
        }
    }

    private fun scheduleFlush(delayMs: Long) {
        val s = scope ?: return
        val cur = flushJob
        if (cur?.isActive == true && delayMs >= NORMAL_FLUSH_DELAY_MS) return
        if (delayMs < NORMAL_FLUSH_DELAY_MS) cur?.cancel()
        flushJob = s.launch(Dispatchers.IO) {
            delay(delayMs)
            flushNow()
        }
    }

    fun flushAsync() {
        if (!_consent.value) return
        val s = scope ?: return
        s.launch(Dispatchers.IO) { flushNow() }
    }

    private fun flushNow() {
        if (!_consent.value || flushing) return
        val client = http ?: return
        flushing = true
        try {
            while (_consent.value) {
                val batch = synchronized(queueLock) {
                    if (queue.isEmpty()) return
                    val out = ArrayList<QueuedEvent>(minOf(queue.size, MAX_BATCH_SIZE))
                    repeat(minOf(queue.size, MAX_BATCH_SIZE)) { out.add(queue.removeFirst()) }
                    out
                }
                val sent = postBatch(client, batch)
                if (!sent) {
                    // Put back at head if there is room, and wait for the next trigger.
                    synchronized(queueLock) {
                        for (ev in batch.asReversed()) {
                            if (queue.size < MAX_QUEUE_SIZE) queue.addFirst(ev)
                        }
                    }
                    return
                }
            }
        } finally {
            flushing = false
        }
    }

    private fun postBatch(client: OkHttpClient, batch: List<QueuedEvent>): Boolean {
        val eventsArr = JSONArray()
        for (ev in batch) {
            val pObj = JSONObject()
            for ((k, v) in ev.params) pObj.put(k, v)
            eventsArr.put(
                JSONObject()
                    .put("name", ev.name)
                    .put("ts", ev.ts)
                    .put("params", pObj),
            )
        }
        val bodyStr = JSONObject()
            .put("device_id", deviceId)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("events", eventsArr)
            .toString()

        val loopback = DebugProps.loopback("debug.xingxuan.stats_api")
        val endpoints = if (loopback != null) {
            listOf("$loopback/api/events")
        } else {
            StoreEndpoints.orderedApiBases().map { "$it/api/events" }
        }

        for (url in endpoints) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        if (loopback == null) StoreEndpoints.recordApiSuccess(url)
                        return true
                    }
                    if (loopback == null && (resp.code >= 500 || resp.code == 403 || resp.code == 404 || resp.code == 408 || resp.code == 429)) {
                        StoreEndpoints.recordApiFailure(url)
                    }
                    Log.w(TAG, "postBatch $url -> HTTP ${resp.code}")
                }
            } catch (e: Exception) {
                if (loopback == null) StoreEndpoints.recordApiFailure(url)
                Log.w(TAG, "postBatch $url failed: ${e.message}")
            }
        }
        return false
    }

    companion object {
        private const val TAG = "StoreStats"
        private const val KEY_CONSENT = "consent"
        private const val KEY_DEVICE_ID = "device_uuid"
        private const val MAX_QUEUE_SIZE = 200
        private const val MAX_BATCH_SIZE = 40
        private const val BATCH_TRIGGER_SIZE = 10
        private const val NORMAL_FLUSH_DELAY_MS = 15_000L
        private const val FAST_FLUSH_DELAY_MS = 1_500L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val STORE_EVENTS = setOf(
            "app_open",
            "tab_view",
            "detail_view",
            "hero_click",
            "chart_switch",
            "install_start",
            "download_done",
            "install_success",
            "install_fail",
            "app_launch",
            "app_uninstall",
            "search_query",
            "search_click",
            "self_update_prompt",
            "self_update_install",
        )

        private val PRIORITY_EVENTS = setOf(
            "download_done",
            "install_success",
            "install_fail",
            "app_uninstall",
            "self_update_install",
        )

        fun normalizeSlot(from: String): String {
            val f = from.trim().lowercase()
            return when {
                f.isEmpty() -> "direct"
                f.startsWith("featured/") || f == "hero" -> "hero"
                f.startsWith("picks/") -> "picks"
                f.startsWith("chart/") -> {
                    val board = f.removePrefix("chart/").substringBefore('/').ifBlank { "overall" }
                    "chart_$board"
                }
                f.startsWith("gh/") || f.startsWith("gh_") -> "github"
                f.startsWith("search/") || f == "search" -> "search"
                f.startsWith("hot/") -> "hot"
                f.startsWith("recent/") -> "recent"
                f.startsWith("installed/") -> "installed"
                f.startsWith("similar/") -> "similar"
                f.startsWith("collection/") || f.startsWith("grid/") -> "collection"
                f.startsWith("cat_") || f.startsWith("sub_") -> "category"
                f == "gentv" -> "gentv"
                f == "menu" -> "menu"
                else -> f.substringBefore('/').take(24)
            }
        }
    }
}

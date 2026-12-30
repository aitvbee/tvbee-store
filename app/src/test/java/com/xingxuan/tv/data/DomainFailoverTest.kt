package com.xingxuan.tv.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.view.Display
import com.xingxuan.tv.install.InstallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DomainFailoverTest {

    private val projectRoot: File = run {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        if (File(cwd, "catalog/catalog.json").exists()) cwd else cwd.parentFile
    }
    private val signedCatalogBytes: ByteArray by lazy { File(projectRoot, "catalog/catalog.json").readBytes() }
    private val signedLatestBytes: ByteArray by lazy { File(projectRoot, "update/latest.json").readBytes() }
    private val validCountsJson = """{"counts":{"smarttube":[1234,56]}}""".toByteArray()
    private val sampleApkBytes = ByteArray(128 * 1024) { (it * 31 + 7).toByte() }
    private val sampleApkSha: String by lazy { sha256Hex(sampleApkBytes) }
    private val sampleImageBytes = ByteArray(4096) { (it * 13 + 3).toByte() }
    private val httpErrorCodes = listOf(400, 403, 404, 408, 429, 500, 502, 503, 504)

    @Before
    fun setUp() {
        StoreEndpoints.resetBreakers()
    }

    // -------------------------------------------------------------------------
    // A. StoreEndpoints circuit breaker & cross-pool ordering
    // -------------------------------------------------------------------------

    @Test
    fun circuitBreakerThresholdResetAndWindowRecovery() {
        val t0 = 1_000_000L
        assertEquals(
            listOf(StoreEndpoints.API_PRIMARY, StoreEndpoints.API_SECONDARY, StoreEndpoints.API_TERTIARY),
            StoreEndpoints.orderedApiBases(t0),
        )
        // 1 failure does not trip
        StoreEndpoints.recordApiFailure("https://store.tvbee.im/catalog.json", t0)
        assertEquals(StoreEndpoints.API_PRIMARY, StoreEndpoints.orderedApiBases(t0 + 100).first())

        // Success resets counter
        StoreEndpoints.recordApiSuccess("https://store.tvbee.im/catalog.json")
        StoreEndpoints.recordApiFailure("https://store.tvbee.im/catalog.json", t0 + 200)
        assertEquals(StoreEndpoints.API_PRIMARY, StoreEndpoints.orderedApiBases(t0 + 250).first())

        // 2nd consecutive failure trips for 15 minutes
        StoreEndpoints.recordApiFailure("https://store.tvbee.im/stats/counts.json", t0 + 300)
        val openUntil = t0 + 300 + 15L * 60L * 1000L
        assertEquals(
            listOf(StoreEndpoints.API_SECONDARY, StoreEndpoints.API_TERTIARY, StoreEndpoints.API_PRIMARY),
            StoreEndpoints.orderedApiBases(openUntil - 1),
        )
        // Recovers automatically once window expires
        assertEquals(
            listOf(StoreEndpoints.API_PRIMARY, StoreEndpoints.API_SECONDARY, StoreEndpoints.API_TERTIARY),
            StoreEndpoints.orderedApiBases(openUntil),
        )
    }

    @Test
    fun apkEntrySignedCdnAndImageRoutesOrdering() {
        val t0 = 2_000_000L
        // 1. Unsigned managed APK URLs route via healthy 3-tier API issuers first (never hit unsigned 403 CDNs)
        for (input in listOf(
            "https://store.tvbee.net/apks/a.apk",
            "https://dl.tvbcdn.im/store/apks/a.apk",
            "https://dl.tvbee.net/store/apks/a.apk",
        )) {
            assertEquals(
                listOf(
                    "https://store.tvbee.im/apks/a.apk",
                    "https://store.tvbee.net/apks/a.apk",
                    "https://store.tvbcdn.com/apks/a.apk",
                ),
                StoreEndpoints.apkEntryRoutes(input, t0),
            )
        }

        // 2. Signed 302 CDN URL preserves exact ?v=&exp=&sig= across dl.tvbcdn.im <-> dl.tvbcdn.com
        val signedLoc = "https://dl.tvbcdn.im/store/update/v1.6.0.apk?v=123&exp=9999&sig=AbCdEf"
        assertEquals(
            listOf(
                "https://dl.tvbcdn.im/store/update/v1.6.0.apk?v=123&exp=9999&sig=AbCdEf",
                "https://dl.tvbcdn.com/store/update/v1.6.0.apk?v=123&exp=9999&sig=AbCdEf",
            ),
            StoreEndpoints.signedCdnRoutes(signedLoc, t0),
        )

        // Trip primary DL CDN -> signedCdnRoutes flips to dl.tvbcdn.com FIRST, and imageRoutes prioritizes healthy API over tripped CDN
        StoreEndpoints.recordDlFailure("https://dl.tvbcdn.im/store/update/v1.6.0.apk", t0)
        StoreEndpoints.recordDlFailure("https://dl.tvbcdn.im/store/update/v1.6.0.apk", t0 + 1)
        assertEquals(
            listOf(
                "https://dl.tvbcdn.com/store/update/v1.6.0.apk?v=123&exp=9999&sig=AbCdEf",
                "https://dl.tvbcdn.im/store/update/v1.6.0.apk?v=123&exp=9999&sig=AbCdEf",
            ),
            StoreEndpoints.signedCdnRoutes(signedLoc, t0 + 10),
        )
        assertEquals(
            listOf(
                "https://dl.tvbcdn.com/store/tiles/a.jpg",
                "https://store.tvbee.im/tiles/a.jpg",
                "https://store.tvbee.net/tiles/a.jpg",
                "https://store.tvbcdn.com/tiles/a.jpg",
                "https://dl.tvbcdn.im/store/tiles/a.jpg",
            ),
            StoreEndpoints.imageRoutes("https://dl.tvbcdn.im/store/tiles/a.jpg", t0 + 10),
        )

        // Trip secondary DL CDN too -> imageRoutes puts healthy API hosts first
        StoreEndpoints.recordDlFailure("https://dl.tvbcdn.com/store/tiles/a.jpg", t0 + 2)
        StoreEndpoints.recordDlFailure("https://dl.tvbcdn.com/store/tiles/a.jpg", t0 + 3)
        assertEquals(
            listOf(
                "https://store.tvbee.im/tiles/a.jpg",
                "https://store.tvbee.net/tiles/a.jpg",
                "https://store.tvbcdn.com/tiles/a.jpg",
                "https://dl.tvbcdn.im/store/tiles/a.jpg",
                "https://dl.tvbcdn.com/store/tiles/a.jpg",
            ),
            StoreEndpoints.imageRoutes("https://dl.tvbcdn.im/store/tiles/a.jpg", t0 + 10),
        )

        // External URL stays untouched
        val external = "https://github.com/org/repo/releases/download/v1/app.apk"
        assertEquals(listOf(external), StoreEndpoints.apkEntryRoutes(external, t0 + 10))
        assertNull(StoreEndpoints.signedCdnRoutes(external, t0 + 10))
    }

    // -------------------------------------------------------------------------
    // B. Coil imageFailoverInterceptor tests
    // -------------------------------------------------------------------------

    @Test
    fun imageFailoverInterceptorHandlesErrorsNoResponseAndBreakerBypass() {
        val faults = httpErrorCodes.map { "HTTP_$it" to FaultAction.Respond(it) } + listOf(
            "ConnectionRefused" to FaultAction.ConnectionRefused,
            "HangTimeout" to FaultAction.Hang,
            "EmptyClose" to FaultAction.EmptyClose,
            "ZeroByte200" to FaultAction.Respond(200, ByteArray(0)),
        )
        for ((label, fault) in faults) {
            StoreEndpoints.resetBreakers()
            val h = Harness(withImageFailover = true) { host, _, _ ->
                if (host == "dl.tvbcdn.im") fault
                else FaultAction.Respond(200, sampleImageBytes, "image/jpeg")
            }
            try {
                h.http.newCall(Request.Builder().url("https://dl.tvbcdn.im/store/tiles/smarttube.jpg").build()).execute().use { resp ->
                    assertTrue("image fault=$label should succeed", resp.isSuccessful)
                    assertEquals(sampleImageBytes.size, resp.body.bytes().size)
                }
                assertEquals(
                    "image fault=$label routes",
                    listOf(
                        "https://dl.tvbcdn.im/store/tiles/smarttube.jpg",
                        "https://dl.tvbcdn.com/store/tiles/smarttube.jpg",
                    ),
                    h.visited,
                )
            } finally {
                h.close()
            }
        }
    }

    @Test
    fun imageFailoverSkipsTrippedCdnAndDoesNotTripOn404() {
        // 404 switches mirrors without tripping the global DL breaker
        val h404 = Harness(withImageFailover = true) { host, _, _ ->
            if (host == "dl.tvbcdn.im") FaultAction.Respond(404)
            else FaultAction.Respond(200, sampleImageBytes, "image/jpeg")
        }
        try {
            repeat(3) {
                h404.http.newCall(Request.Builder().url("https://dl.tvbcdn.im/store/tiles/missing.jpg").build()).execute().close()
            }
            assertEquals(StoreEndpoints.DL_PRIMARY, StoreEndpoints.preferredDlBase())
        } finally {
            h404.close()
        }

        // 503 x2 trips dl.tvbcdn.im -> even stale cached URL pointing to dl.tvbcdn.im jumps straight to dl.tvbcdn.com
        StoreEndpoints.resetBreakers()
        val h503 = Harness(withImageFailover = true) { host, _, _ ->
            if (host == "dl.tvbcdn.im") FaultAction.Respond(503)
            else FaultAction.Respond(200, sampleImageBytes, "image/jpeg")
        }
        try {
            repeat(2) {
                h503.http.newCall(Request.Builder().url("https://dl.tvbcdn.im/store/tiles/a.jpg").build()).execute().close()
            }
            h503.visited.clear()
            h503.http.newCall(Request.Builder().url("https://dl.tvbcdn.im/store/tiles/stale_cached.jpg").build()).execute().use { r ->
                assertTrue(r.isSuccessful)
            }
            assertEquals(listOf("https://dl.tvbcdn.com/store/tiles/stale_cached.jpg"), h503.visited)
        } finally {
            h503.close()
        }

        // External image URL is never rewritten
        val hExt = Harness(withImageFailover = true) { _, _, _ -> FaultAction.Respond(503) }
        try {
            hExt.http.newCall(Request.Builder().url("https://cdn.jsdelivr.net/gh/a/b/1.png").build()).execute().use { r ->
                assertEquals(503, r.code)
            }
            assertEquals(listOf("https://cdn.jsdelivr.net/gh/a/b/1.png"), hExt.visited)
        } finally {
            hExt.close()
        }
    }

    // -------------------------------------------------------------------------
    // C0. CatalogRepository full failover tests
    // -------------------------------------------------------------------------

    @Test
    fun catalogRepositoryFailoverAcrossHttpErrorsNoResponseAndCircuitBreaker() {
        val faults = httpErrorCodes.map { "HTTP_$it" to FaultAction.Respond(it) } + listOf(
            "ConnectionRefused" to FaultAction.ConnectionRefused,
            "HangTimeout" to FaultAction.Hang,
            "EmptyClose" to FaultAction.EmptyClose,
            "TruncatedBody" to FaultAction.Truncated(signedCatalogBytes.size, signedCatalogBytes.copyOf(128)),
            "Empty200" to FaultAction.Respond(200, ByteArray(0)),
            "HtmlHijack" to FaultAction.Respond(200, "<html>portal</html>".toByteArray()),
            "BadSignature" to FaultAction.Respond(200, tamper(signedCatalogBytes)),
        )
        for ((label, fault) in faults) {
            StoreEndpoints.resetBreakers()
            val h = Harness { host, _, _ ->
                if (host == "store.tvbee.im") fault
                else FaultAction.Respond(200, signedCatalogBytes, "application/json")
            }
            try {
                val repo = CatalogRepository(TestContext(), h.http)
                runBlocking { repo.fetchRemote() }
                assertTrue("catalog fault=$label loaded", repo.catalog.value.apps.size > 1)
                assertEquals(
                    "catalog fault=$label routes",
                    listOf("https://store.tvbee.im/catalog.json", "https://store.tvbee.net/catalog.json"),
                    h.visited,
                )
            } finally {
                h.close()
            }
        }

        // 3-tier failover + breaker skip on 3rd fetch
        StoreEndpoints.resetBreakers()
        val h3 = Harness { host, _, _ ->
            when (host) {
                "store.tvbee.im" -> FaultAction.Respond(503)
                "store.tvbee.net" -> FaultAction.Respond(502)
                else -> FaultAction.Respond(200, signedCatalogBytes, "application/json")
            }
        }
        try {
            val repo = CatalogRepository(TestContext(), h3.http)
            runBlocking { repo.fetchRemote() }
            runBlocking { repo.fetchRemote() }
            h3.visited.clear()
            runBlocking { repo.fetchRemote() }
            assertEquals(listOf("https://store.tvbcdn.com/catalog.json"), h3.visited)
        } finally {
            h3.close()
        }
    }

    // -------------------------------------------------------------------------
    // C. SelfUpdater per-base dual-manifest fallback & fault tests
    // -------------------------------------------------------------------------

    private val fetchLatestMethod = SelfUpdater::class.java.declaredMethods
        .first { it.name.startsWith("fetchLatestJson") }
        .apply { isAccessible = true }

    @Test
    fun selfUpdaterFallsBackToSameHostLegacyManifestWithoutHittingDeadTertiary() {
        val h = Harness { host, path, _ ->
            when {
                host == "store.tvbcdn.com" -> FaultAction.Hang
                path.endsWith("latest-v2.json") -> FaultAction.Respond(404)
                else -> FaultAction.Respond(200, signedLatestBytes, "application/json")
            }
        }
        try {
            val updater = SelfUpdater(TestContext(), h.http)
            val res = fetchLatestMethod.invoke(updater) as Result<*>?
            assertNotNull(res)
            assertTrue(res!!.isSuccess && res.getOrNull() != null)
            assertEquals(
                listOf(
                    "https://store.tvbee.im/update/latest-v2.json",
                    "https://store.tvbee.im/update/latest.json",
                ),
                h.visited,
            )
        } finally {
            h.close()
        }
    }

    @Test
    fun selfUpdaterDoesNotHitBrokenPrimaryTwiceWhenV2Missing() {
        val h = Harness { host, path, _ ->
            when {
                host == "store.tvbee.im" -> FaultAction.Hang
                path.endsWith("latest-v2.json") -> FaultAction.Respond(404)
                else -> FaultAction.Respond(200, signedLatestBytes, "application/json")
            }
        }
        try {
            val updater = SelfUpdater(TestContext(), h.http)
            val res = fetchLatestMethod.invoke(updater) as Result<*>?
            assertNotNull(res)
            assertTrue(res!!.isSuccess && res.getOrNull() != null)
            assertEquals(
                listOf(
                    "https://store.tvbee.im/update/latest-v2.json",
                    "https://store.tvbee.net/update/latest-v2.json",
                    "https://store.tvbee.net/update/latest.json",
                ),
                h.visited,
            )
        } finally {
            h.close()
        }
    }

    @Test
    fun selfUpdaterFailoverAcrossAllErrorsAndNoResponseFaults() {
        val faults = httpErrorCodes.filter { it != 404 }.map { "HTTP_$it" to FaultAction.Respond(it) } + listOf(
            "ConnectionRefused" to FaultAction.ConnectionRefused,
            "HangTimeout" to FaultAction.Hang,
            "EmptyClose" to FaultAction.EmptyClose,
            "TruncatedBody" to FaultAction.Truncated(signedLatestBytes.size, signedLatestBytes.copyOf(64)),
            "Empty200" to FaultAction.Respond(200, ByteArray(0)),
            "HtmlHijack" to FaultAction.Respond(200, "<html>login</html>".toByteArray()),
            "BadSignature" to FaultAction.Respond(200, tamper(signedLatestBytes)),
        )
        for ((label, fault) in faults) {
            StoreEndpoints.resetBreakers()
            val h = Harness { host, _, _ ->
                if (host == "store.tvbee.im") fault
                else FaultAction.Respond(200, signedLatestBytes, "application/json")
            }
            try {
                val res = fetchLatestMethod.invoke(SelfUpdater(TestContext(), h.http)) as Result<*>?
                assertTrue("SelfUpdater fault=$label", res != null && res.isSuccess && res.getOrNull() != null)
                assertEquals(
                    "SelfUpdater fault=$label routes",
                    listOf(
                        "https://store.tvbee.im/update/latest-v2.json",
                        "https://store.tvbee.net/update/latest-v2.json",
                    ),
                    h.visited,
                )
            } finally {
                h.close()
            }
        }
    }

    @Test
    fun selfUpdaterAll404ClearsCacheWhileMixedErrorsPreserveCache() {
        val h1 = Harness { _, _, _ -> FaultAction.Respond(404) }
        try {
            val res = fetchLatestMethod.invoke(SelfUpdater(TestContext(), h1.http)) as Result<*>?
            assertTrue(res != null && res.isSuccess && res.getOrNull() == null)
        } finally {
            h1.close()
        }

        StoreEndpoints.resetBreakers()
        val h2 = Harness { host, _, _ ->
            if (host == "store.tvbcdn.com") FaultAction.Respond(500) else FaultAction.Respond(404)
        }
        try {
            val res = fetchLatestMethod.invoke(SelfUpdater(TestContext(), h2.http)) as Result<*>?
            assertNull(res)
        } finally {
            h2.close()
        }
    }

    // -------------------------------------------------------------------------
    // D. InstallManager.download() dual-CDN + API fallback tests
    // -------------------------------------------------------------------------

    private val downloadMethod = InstallManager::class.java.getDeclaredMethod(
        "download",
        AppEntry::class.java,
        ApkAsset::class.java,
        kotlin.coroutines.Continuation::class.java,
    ).apply { isAccessible = true }

    private fun makeApp(url: String): Pair<AppEntry, ApkAsset> {
        val asset = ApkAsset(name = "test.apk", size = sampleApkBytes.size.toLong(), url = url, sha256 = sampleApkSha)
        val app = AppEntry(
            id = "testapp", name = "TestApp", category = "video", subtitle = "", description = "",
            release = Release(tag = "v1.0", assets = listOf(asset)), tile = "",
        )
        return app to asset
    }

    private fun runDownload(h: Harness, app: AppEntry, asset: ApkAsset): File {
        val ctx = TestContext()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val cat = CatalogRepository(ctx, h.http)
        val mgr = InstallManager(ctx, h.http, cat, scope, MutableStateFlow(null), Analytics(ctx))
        try {
            return runBlocking {
                kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn { cont ->
                    downloadMethod.invoke(mgr, app, asset, cont)
                }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun installManagerSigned302FailoverPreservesSigAcrossDualCdns() {
        val signedQuery = "v=1797998213&exp=1798637334&sig=ValidToken99"
        val faults = httpErrorCodes.map { "HTTP_$it" to FaultAction.Respond(it) } + listOf(
            "ConnectionRefused" to FaultAction.ConnectionRefused,
            "HangTimeout" to FaultAction.Hang,
            "EmptyClose" to FaultAction.EmptyClose,
            "TruncatedBody" to FaultAction.Truncated(sampleApkBytes.size, sampleApkBytes.copyOf(16 * 1024)),
            "ZeroByte200" to FaultAction.Respond(200, ByteArray(0)),
            "TamperedSha256" to FaultAction.Respond(200, tamper(sampleApkBytes)),
        )
        for ((label, fault) in faults) {
            StoreEndpoints.resetBreakers()
            val h = Harness { host, path, _ ->
                when {
                    host == "store.tvbee.im" -> FaultAction.Respond(
                        302,
                        headers = mapOf("Location" to "https://dl.tvbcdn.im/store/update/app.apk?$signedQuery"),
                    )
                    host == "dl.tvbcdn.im" -> fault
                    host == "dl.tvbcdn.com" && path.endsWith("?$signedQuery") -> FaultAction.Respond(200, sampleApkBytes)
                    else -> FaultAction.Respond(403)
                }
            }
            try {
                val (app, asset) = makeApp("https://store.tvbee.net/update/app.apk")
                val file = runDownload(h, app, asset)
                assertEquals("signed CDN fault=$label sha", sampleApkSha, sha256Hex(file.readBytes()))
                assertEquals(
                    "signed CDN fault=$label routes",
                    listOf(
                        "https://store.tvbee.im/update/app.apk",
                        "https://dl.tvbcdn.im/store/update/app.apk?$signedQuery",
                        "https://dl.tvbcdn.com/store/update/app.apk?$signedQuery",
                    ),
                    h.visited,
                )
            } finally {
                h.close()
            }
        }
    }

    @Test
    fun installManagerTrippedPrimaryCdnRedirectsStraightToBackupCdnWithSameSig() {
        val signedQuery = "exp=1798637334&sig=SharedSecretSig"
        val h = Harness { host, path, _ ->
            when {
                host == "store.tvbee.im" -> FaultAction.Respond(
                    302,
                    headers = mapOf("Location" to "https://dl.tvbcdn.im/store/update/app.apk?$signedQuery"),
                )
                host == "dl.tvbcdn.im" -> FaultAction.Respond(503)
                host == "dl.tvbcdn.com" && path.endsWith("?$signedQuery") -> FaultAction.Respond(200, sampleApkBytes)
                else -> FaultAction.Respond(403)
            }
        }
        try {
            val (app, asset) = makeApp("https://store.tvbee.im/update/app.apk")
            // 2 failures on dl.tvbcdn.im trip dlCircuit without harming healthy store.tvbee.im
            runDownload(h, app, asset)
            runDownload(h, app, asset)
            h.visited.clear()
            // 3rd download: store.tvbee.im still 302s to dl.tvbcdn.im?...sig=, client jumps straight to dl.tvbcdn.com?...sig=
            val file = runDownload(h, app, asset)
            assertEquals(sampleApkBytes.size.toLong(), file.length())
            assertEquals(
                listOf(
                    "https://store.tvbee.im/update/app.apk",
                    "https://dl.tvbcdn.com/store/update/app.apk?$signedQuery",
                ),
                h.visited,
            )
        } finally {
            h.close()
        }
    }

    @Test
    fun installManagerApiIssuerFailoverDirect200AndExpiredSigReissue() {
        // 1. Direct 200 (current Cloudflare /apks/ path): 0 unnecessary 403 hits on dl.tvbcdn.*, falls back across API pool
        val hDirect = Harness { host, _, _ ->
            if (host == "store.tvbee.im") FaultAction.Hang
            else FaultAction.Respond(200, sampleApkBytes)
        }
        try {
            val (app, asset) = makeApp("https://store.tvbee.net/apks/test/app.apk")
            assertEquals(sampleApkBytes.size.toLong(), runDownload(hDirect, app, asset).length())
            assertEquals(
                listOf("https://store.tvbee.im/apks/test/app.apk", "https://store.tvbee.net/apks/test/app.apk"),
                hDirect.visited,
            )
        } finally {
            hDirect.close()
        }

        // 2. If primary API issues an invalid/expired sig (403 on both CDNs), fall back to secondary API to re-issue a fresh sig
        StoreEndpoints.resetBreakers()
        val hReissue = Harness { host, path, _ ->
            when {
                host == "store.tvbee.im" -> FaultAction.Respond(
                    302,
                    headers = mapOf("Location" to "https://dl.tvbcdn.im/store/update/app.apk?exp=1&sig=expired"),
                )
                host == "store.tvbee.net" -> FaultAction.Respond(
                    302,
                    headers = mapOf("Location" to "https://dl.tvbcdn.im/store/update/app.apk?exp=9999&sig=fresh"),
                )
                host.startsWith("dl.tvbcdn.") && path.contains("sig=expired") -> FaultAction.Respond(403)
                host.startsWith("dl.tvbcdn.") && path.contains("sig=fresh") -> FaultAction.Respond(200, sampleApkBytes)
                else -> FaultAction.Respond(500)
            }
        }
        try {
            val (app, asset) = makeApp("https://store.tvbee.net/update/app.apk")
            assertEquals(sampleApkBytes.size.toLong(), runDownload(hReissue, app, asset).length())
            assertEquals("https://dl.tvbcdn.im/store/update/app.apk?exp=9999&sig=fresh", hReissue.visited.last())
        } finally {
            hReissue.close()
        }
    }

    // -------------------------------------------------------------------------
    // E. StoreStatsRepository & Analytics tests
    // -------------------------------------------------------------------------

    @Test
    fun storeStatsRepositoryFailoverAcrossAllFaults() {
        val faults = httpErrorCodes.map { "HTTP_$it" to FaultAction.Respond(it) } + listOf(
            "ConnectionRefused" to FaultAction.ConnectionRefused,
            "HangTimeout" to FaultAction.Hang,
            "EmptyClose" to FaultAction.EmptyClose,
            "TruncatedBody" to FaultAction.Truncated(validCountsJson.size, validCountsJson.copyOf(5)),
            "MissingCountsKey" to FaultAction.Respond(200, """{"ok":true}""".toByteArray()),
            "HtmlHijack" to FaultAction.Respond(200, "<html>err</html>".toByteArray()),
        )
        for ((label, fault) in faults) {
            StoreEndpoints.resetBreakers()
            val h = Harness { host, _, _ ->
                if (host == "store.tvbee.im") fault else FaultAction.Respond(200, validCountsJson, "application/json")
            }
            try {
                val repo = StoreStatsRepository(TestContext(), h.http)
                runBlocking { repo.fetchRemote() }
                assertEquals("stats fault=$label", 1234L, repo.counts.value["smarttube"]?.total)
                assertEquals(
                    listOf("https://store.tvbee.im/stats/counts.json", "https://store.tvbee.net/stats/counts.json"),
                    h.visited,
                )
            } finally {
                h.close()
            }
        }
    }

    @Test
    fun analyticsPostBatchFailoverAndBreakerCodes() {
        val postBatch = Analytics::class.java.declaredMethods.first { it.name == "postBatch" }.apply { isAccessible = true }
        val evCls = Class.forName("com.xingxuan.tv.data.Analytics\$QueuedEvent")
        val evCtor = evCls.getDeclaredConstructor(String::class.java, Long::class.javaPrimitiveType, Map::class.java).apply { isAccessible = true }
        val ev = evCtor.newInstance("app_open", 1700000000L, mapOf("k" to "v"))

        // 403 / 404 / 408 / 429 / 500 / 502 / 503 / 504 + network errors all failover AND trip breaker after 2x
        val trippingFaults = listOf(403, 404, 408, 429, 500, 502, 503, 504).map { "HTTP_$it" to FaultAction.Respond(it) } + listOf(
            "ConnectionRefused" to FaultAction.ConnectionRefused,
            "HangTimeout" to FaultAction.Hang,
            "EmptyClose" to FaultAction.EmptyClose,
        )
        for ((label, fault) in trippingFaults) {
            StoreEndpoints.resetBreakers()
            val h = Harness { host, _, _ ->
                if (host == "store.tvbee.im") fault else FaultAction.Respond(200, """{"ok":true}""".toByteArray(), "application/json")
            }
            try {
                val analytics = Analytics(TestContext())
                assertTrue("1st $label", postBatch.invoke(analytics, h.http, listOf(ev)) as Boolean)
                assertTrue("2nd $label", postBatch.invoke(analytics, h.http, listOf(ev)) as Boolean)
                assertEquals("breaker tripped for $label", StoreEndpoints.API_SECONDARY, StoreEndpoints.orderedApiBases().first())
            } finally {
                h.close()
            }
        }

        // HTTP 400 (bad payload) still fails over, but does NOT trip the global API breaker
        StoreEndpoints.resetBreakers()
        val h400 = Harness { host, _, _ ->
            if (host == "store.tvbee.im") FaultAction.Respond(400) else FaultAction.Respond(200, """{"ok":true}""".toByteArray())
        }
        try {
            val analytics = Analytics(TestContext())
            repeat(2) { assertTrue(postBatch.invoke(analytics, h400.http, listOf(ev)) as Boolean) }
            assertEquals(StoreEndpoints.API_PRIMARY, StoreEndpoints.orderedApiBases().first())
        } finally {
            h400.close()
        }
    }

    // -------------------------------------------------------------------------
    // Test infrastructure: real local TCP fault server + minimal TestContext
    // -------------------------------------------------------------------------

    private sealed interface FaultAction {
        data class Respond(
            val code: Int,
            val body: ByteArray = ByteArray(0),
            val contentType: String = "application/octet-stream",
            val headers: Map<String, String> = emptyMap(),
        ) : FaultAction
        data object Hang : FaultAction
        data object EmptyClose : FaultAction
        data class Truncated(val declaredLength: Int, val partialBody: ByteArray) : FaultAction
        data object ConnectionRefused : FaultAction
    }

    private class FaultTcpServer(private val handler: (host: String, path: String, method: String) -> FaultAction) {
        private val server = ServerSocket(0)
        val port: Int = server.localPort
        val closedPort: Int = ServerSocket(0).use { it.localPort }
        private val pool = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        @Volatile private var running = true
        private val hangingSockets = CopyOnWriteArrayList<Socket>()

        init {
            pool.submit {
                while (running) {
                    val sock = try { server.accept() } catch (_: Exception) { break }
                    pool.submit { handleClient(sock) }
                }
            }
        }

        private fun handleClient(sock: Socket) {
            try {
                sock.soTimeout = 5000
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val reqLine = reader.readLine() ?: return
                val parts = reqLine.split(" ")
                val method = parts.getOrElse(0) { "GET" }
                var origHost = ""
                val origPath = parts.getOrElse(1) { "/" }
                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val k = line.substring(0, idx).trim().lowercase()
                        val v = line.substring(idx + 1).trim()
                        when (k) {
                            "x-orig-host" -> origHost = v
                            "content-length" -> contentLength = v.toIntOrNull() ?: 0
                        }
                    }
                }
                if (contentLength > 0) {
                    val buf = CharArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = reader.read(buf, read, contentLength - read)
                        if (n < 0) break
                        read += n
                    }
                }
                when (val action = handler(origHost, origPath, method)) {
                    is FaultAction.Hang -> {
                        hangingSockets.add(sock)
                        try { Thread.sleep(10_000) } catch (_: InterruptedException) {}
                        runCatching { sock.close() }
                    }
                    is FaultAction.EmptyClose -> sock.close()
                    is FaultAction.Truncated -> {
                        val out = sock.getOutputStream()
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: ${action.declaredLength}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(action.partialBody)
                        out.flush()
                        sock.close()
                    }
                    is FaultAction.Respond -> {
                        val out = sock.getOutputStream()
                        val sb = StringBuilder()
                        sb.append("HTTP/1.1 ${action.code} Status\r\n")
                        sb.append("Content-Type: ${action.contentType}\r\n")
                        sb.append("Content-Length: ${action.body.size}\r\n")
                        sb.append("Connection: close\r\n")
                        for ((k, v) in action.headers) sb.append("$k: $v\r\n")
                        sb.append("\r\n")
                        out.write(sb.toString().toByteArray())
                        if (action.body.isNotEmpty() && method != "HEAD") out.write(action.body)
                        out.flush()
                        sock.close()
                    }
                    is FaultAction.ConnectionRefused -> sock.close()
                }
            } catch (_: Exception) {
                runCatching { sock.close() }
            }
        }

        fun close() {
            running = false
            hangingSockets.forEach { runCatching { it.close() } }
            runCatching { server.close() }
            pool.shutdownNow()
        }
    }

    private class Harness(
        withImageFailover: Boolean = false,
        private val routePolicy: (host: String, path: String, method: String) -> FaultAction,
    ) {
        val visited = CopyOnWriteArrayList<String>()
        val server = FaultTcpServer(routePolicy)

        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(500, TimeUnit.MILLISECONDS)
            .readTimeout(500, TimeUnit.MILLISECONDS)
            .writeTimeout(500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .apply {
                if (withImageFailover) addInterceptor(StoreEndpoints.imageFailoverInterceptor())
            }
            .addInterceptor(Interceptor { chain ->
                val orig = chain.request()
                val origUrl = orig.url.toString()
                val host = orig.url.host
                val path = orig.url.encodedPath + (orig.url.encodedQuery?.let { "?$it" } ?: "")
                visited.add(origUrl)
                val action = routePolicy(host, path, orig.method)
                val targetPort = if (action is FaultAction.ConnectionRefused) server.closedPort else server.port
                val rewritten = orig.newBuilder()
                    .url("http://127.0.0.1:$targetPort$path".toHttpUrl())
                    .header("X-Orig-Host", host)
                    .build()
                chain.proceed(rewritten)
            })
            .build()

        fun close() = server.close()
    }

    private fun tamper(src: ByteArray): ByteArray = src.copyOf().also {
        val idx = minOf(20, it.lastIndex)
        it[idx] = if (it[idx] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class TestContext : Context() {
        private val root = File(System.getProperty("java.io.tmpdir"), "tvbee-unit-${System.nanoTime()}").apply { mkdirs() }
        private val files = File(root, "files").apply { mkdirs() }
        private val cache = File(root, "cache").apply { mkdirs() }
        private val prefs = ConcurrentHashMap<String, SharedPreferences>()

        override fun getFilesDir(): File = files
        override fun getCacheDir(): File = cache
        override fun getPackageName(): String = "com.xingxuan.tv"
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            prefs.computeIfAbsent(name) { MemoryPrefs() }

        override fun getPackageManager(): PackageManager = object : PackageManager() {
            override fun getPackageInfo(packageName: String, flags: Int): PackageInfo =
                throw NameNotFoundException(packageName)
            override fun getPackageInfo(versionedPackage: android.content.pm.VersionedPackage, flags: Int): PackageInfo =
                throw NameNotFoundException(versionedPackage.packageName)
            override fun currentToCanonicalPackageNames(packageNames: Array<out String>) = emptyArray<String>()
            override fun canonicalToCurrentPackageNames(packageNames: Array<out String>) = emptyArray<String>()
            override fun getLaunchIntentForPackage(packageName: String): Intent? = null
            override fun getLeanbackLaunchIntentForPackage(packageName: String): Intent? = null
            override fun getPackageGids(packageName: String) = IntArray(0)
            override fun getPackageGids(packageName: String, flags: Int) = IntArray(0)
            override fun getPackageUid(packageName: String, flags: Int) = 0
            override fun getPermissionInfo(permName: String, flags: Int) = throw NameNotFoundException(permName)
            override fun queryPermissionsByGroup(permissionGroup: String?, flags: Int) = emptyList<android.content.pm.PermissionInfo>()
            override fun getPermissionGroupInfo(groupName: String, flags: Int) = throw NameNotFoundException(groupName)
            override fun getAllPermissionGroups(flags: Int) = emptyList<android.content.pm.PermissionGroupInfo>()
            override fun getApplicationInfo(packageName: String, flags: Int) = throw NameNotFoundException(packageName)
            override fun getActivityInfo(component: ComponentName, flags: Int) = throw NameNotFoundException(component.className)
            override fun getReceiverInfo(component: ComponentName, flags: Int) = throw NameNotFoundException(component.className)
            override fun getServiceInfo(component: ComponentName, flags: Int) = throw NameNotFoundException(component.className)
            override fun getProviderInfo(component: ComponentName, flags: Int) = throw NameNotFoundException(component.className)
            override fun getInstalledPackages(flags: Int) = emptyList<PackageInfo>()
            override fun getPackagesHoldingPermissions(permissions: Array<out String>, flags: Int) = emptyList<PackageInfo>()
            override fun checkPermission(permName: String, packageName: String) = PERMISSION_DENIED
            override fun isPermissionRevokedByPolicy(permName: String, packageName: String) = false
            override fun addPermission(info: android.content.pm.PermissionInfo) = false
            override fun addPermissionAsync(info: android.content.pm.PermissionInfo) = false
            override fun removePermission(permName: String) {}
            override fun checkSignatures(packageName1: String, packageName2: String) = SIGNATURE_NO_MATCH
            override fun checkSignatures(uid1: Int, uid2: Int) = SIGNATURE_NO_MATCH
            override fun getPackagesForUid(uid: Int): Array<String>? = null
            override fun getNameForUid(uid: Int): String? = null
            override fun getInstalledApplications(flags: Int) = emptyList<ApplicationInfo>()
            override fun isInstantApp() = false
            override fun isInstantApp(packageName: String) = false
            override fun getInstantAppCookieMaxBytes() = 0
            override fun getInstantAppCookie() = ByteArray(0)
            override fun clearInstantAppCookie() {}
            override fun updateInstantAppCookie(cookie: ByteArray?) {}
            override fun getSystemSharedLibraryNames(): Array<String>? = null
            override fun getSharedLibraries(flags: Int) = emptyList<android.content.pm.SharedLibraryInfo>()
            override fun getChangedPackages(sequenceNumber: Int) = null
            override fun getSystemAvailableFeatures() = emptyArray<android.content.pm.FeatureInfo>()
            override fun hasSystemFeature(featureName: String) = false
            override fun hasSystemFeature(featureName: String, version: Int) = false
            override fun resolveActivity(intent: Intent, flags: Int) = null
            override fun queryIntentActivities(intent: Intent, flags: Int) = emptyList<android.content.pm.ResolveInfo>()
            override fun queryIntentActivityOptions(caller: ComponentName?, specifics: Array<out Intent>?, intent: Intent, flags: Int) = emptyList<android.content.pm.ResolveInfo>()
            override fun queryBroadcastReceivers(intent: Intent, flags: Int) = emptyList<android.content.pm.ResolveInfo>()
            override fun resolveService(intent: Intent, flags: Int) = null
            override fun queryIntentServices(intent: Intent, flags: Int) = emptyList<android.content.pm.ResolveInfo>()
            override fun queryIntentContentProviders(intent: Intent, flags: Int) = emptyList<android.content.pm.ResolveInfo>()
            override fun resolveContentProvider(authority: String, flags: Int) = null
            override fun queryContentProviders(processName: String?, uid: Int, flags: Int) = emptyList<android.content.pm.ProviderInfo>()
            override fun getInstrumentationInfo(className: ComponentName, flags: Int) = throw NameNotFoundException(className.className)
            override fun queryInstrumentation(targetPackage: String, flags: Int) = emptyList<android.content.pm.InstrumentationInfo>()
            override fun getDrawable(packageName: String, resid: Int, appInfo: ApplicationInfo?): Drawable? = null
            override fun getActivityIcon(activityName: ComponentName) = throw NameNotFoundException(activityName.className)
            override fun getActivityIcon(intent: Intent) = throw NameNotFoundException("")
            override fun getActivityBanner(activityName: ComponentName): Drawable? = null
            override fun getActivityBanner(intent: Intent): Drawable? = null
            override fun getDefaultActivityIcon(): Drawable = throw UnsupportedOperationException()
            override fun getApplicationIcon(info: ApplicationInfo): Drawable = throw UnsupportedOperationException()
            override fun getApplicationIcon(packageName: String): Drawable = throw NameNotFoundException(packageName)
            override fun getApplicationBanner(info: ApplicationInfo): Drawable? = null
            override fun getApplicationBanner(packageName: String): Drawable? = null
            override fun getActivityLogo(activityName: ComponentName): Drawable? = null
            override fun getActivityLogo(intent: Intent): Drawable? = null
            override fun getApplicationLogo(info: ApplicationInfo): Drawable? = null
            override fun getApplicationLogo(packageName: String): Drawable? = null
            override fun getUserBadgedIcon(drawable: Drawable, user: UserHandle): Drawable = drawable
            override fun getUserBadgedDrawableForDensity(drawable: Drawable, user: UserHandle, badgeLocation: android.graphics.Rect?, badgeDensity: Int): Drawable = drawable
            override fun getUserBadgedLabel(label: CharSequence, user: UserHandle): CharSequence = label
            override fun getText(packageName: String, resid: Int, appInfo: ApplicationInfo?): CharSequence? = null
            override fun getXml(packageName: String, resid: Int, appInfo: ApplicationInfo?) = null
            override fun getApplicationLabel(info: ApplicationInfo): CharSequence = ""
            override fun getResourcesForActivity(activityName: ComponentName) = throw NameNotFoundException(activityName.className)
            override fun getResourcesForApplication(app: ApplicationInfo) = throw NameNotFoundException("")
            override fun getResourcesForApplication(packageName: String) = throw NameNotFoundException(packageName)
            override fun verifyPendingInstall(id: Int, verificationCode: Int) {}
            override fun extendVerificationTimeout(id: Int, verificationCodeAtTimeout: Int, millisecondsAfterTimeout: Long) {}
            override fun setInstallerPackageName(targetPackage: String, installerPackageName: String?) {}
            override fun getInstallerPackageName(packageName: String): String? = null
            override fun addPackageToPreferred(packageName: String) {}
            override fun removePackageFromPreferred(packageName: String) {}
            override fun getPreferredPackages(flags: Int) = emptyList<PackageInfo>()
            override fun addPreferredActivity(filter: IntentFilter, match: Int, set: Array<out ComponentName>?, activity: ComponentName) {}
            override fun clearPackagePreferredActivities(packageName: String) {}
            override fun getPreferredActivities(outFilters: MutableList<IntentFilter>, outActivities: MutableList<ComponentName>, packageName: String?) = 0
            override fun setComponentEnabledSetting(componentName: ComponentName, newState: Int, flags: Int) {}
            override fun getComponentEnabledSetting(componentName: ComponentName) = COMPONENT_ENABLED_STATE_DEFAULT
            override fun setApplicationEnabledSetting(packageName: String, newState: Int, flags: Int) {}
            override fun getApplicationEnabledSetting(packageName: String) = COMPONENT_ENABLED_STATE_DEFAULT
            override fun isSafeMode() = false
            override fun setApplicationCategoryHint(packageName: String, categoryHint: Int) {}
            override fun getPackageInstaller(): android.content.pm.PackageInstaller = throw UnsupportedOperationException()
            override fun canRequestPackageInstalls() = true
        }

        private val assetMgr = AssetManager().apply {
            putAsset(
                "catalog.json",
                """{"schemaVersion":1,"minAppVersion":1,"generatedAt":"2025-01-01T00:00:00Z","apps":[{"id":"smarttube","name":"SmartTube","category":"video","subtitle":"s","description":"d","release":{"tag":"v1.0","assets":[{"name":"a.apk","size":10,"url":"https://store.tvbee.net/apks/a.apk"}]},"tile":"tiles/smarttube.jpg"}]}""",
            )
            putDir("tiles", "smarttube.jpg")
            putDir("ambient")
            putDir("hero")
        }

        override fun getAssets(): AssetManager = assetMgr
        override fun getResources(): Resources = throw UnsupportedOperationException()
        override fun getContentResolver(): ContentResolver = throw UnsupportedOperationException()
        override fun getMainLooper(): Looper = Looper.getMainLooper()
        override fun getApplicationContext(): Context = this
        override fun setTheme(resid: Int) {}
        override fun getTheme(): Resources.Theme = throw UnsupportedOperationException()
        override fun getClassLoader(): ClassLoader = javaClass.classLoader!!
        override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
        override fun getPackageResourcePath(): String = ""
        override fun getPackageCodePath(): String = ""
        override fun moveSharedPreferencesFrom(sourceContext: Context?, name: String?) = false
        override fun deleteSharedPreferences(name: String?) = false
        override fun openFileInput(name: String?): FileInputStream = throw UnsupportedOperationException()
        override fun openFileOutput(name: String?, mode: Int): FileOutputStream = throw UnsupportedOperationException()
        override fun deleteFile(name: String?) = false
        override fun getFileStreamPath(name: String?) = File(files, name ?: "")
        override fun getDataDir() = root
        override fun getNoBackupFilesDir() = files
        override fun getExternalFilesDir(type: String?): File? = null
        override fun getExternalFilesDirs(type: String?) = emptyArray<File>()
        override fun getObbDir(): File? = null
        override fun getObbDirs() = emptyArray<File>()
        override fun getCodeCacheDir() = cache
        override fun getExternalCacheDir(): File? = null
        override fun getExternalCacheDirs() = emptyArray<File>()
        override fun getExternalMediaDirs() = emptyArray<File>()
        override fun fileList() = emptyArray<String>()
        override fun getDir(name: String?, mode: Int) = File(root, name ?: "dir").apply { mkdirs() }
        override fun openOrCreateDatabase(name: String?, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase = throw UnsupportedOperationException()
        override fun openOrCreateDatabase(name: String?, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase = throw UnsupportedOperationException()
        override fun moveDatabaseFrom(sourceContext: Context?, name: String?) = false
        override fun deleteDatabase(name: String?) = false
        override fun getDatabasePath(name: String?) = File(root, name ?: "db")
        override fun databaseList() = emptyArray<String>()
        override fun getWallpaper(): Drawable = throw UnsupportedOperationException()
        override fun peekWallpaper(): Drawable = throw UnsupportedOperationException()
        override fun getWallpaperDesiredMinimumWidth() = 0
        override fun getWallpaperDesiredMinimumHeight() = 0
        override fun setWallpaper(bitmap: Bitmap?) {}
        override fun setWallpaper(data: InputStream?) {}
        override fun clearWallpaper() {}
        override fun startActivity(intent: Intent?) {}
        override fun startActivity(intent: Intent?, options: Bundle?) {}
        override fun startActivities(intents: Array<out Intent>?) {}
        override fun startActivities(intents: Array<out Intent>?, options: Bundle?) {}
        override fun startIntentSender(intent: IntentSender?, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int) {}
        override fun startIntentSender(intent: IntentSender?, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?) {}
        override fun sendBroadcast(intent: Intent?) {}
        override fun sendBroadcast(intent: Intent?, receiverPermission: String?) {}
        override fun sendOrderedBroadcast(intent: Intent?, receiverPermission: String?) {}
        override fun sendOrderedBroadcast(intent: Intent, receiverPermission: String?, resultReceiver: BroadcastReceiver?, scheduler: Handler?, initialCode: Int, initialData: String?, initialExtras: Bundle?) {}
        override fun sendBroadcastAsUser(intent: Intent?, user: UserHandle?) {}
        override fun sendBroadcastAsUser(intent: Intent?, user: UserHandle?, receiverPermission: String?) {}
        override fun sendOrderedBroadcastAsUser(intent: Intent?, user: UserHandle?, receiverPermission: String?, resultReceiver: BroadcastReceiver?, scheduler: Handler?, initialCode: Int, initialData: String?, initialExtras: Bundle?) {}
        override fun sendStickyBroadcast(intent: Intent?) {}
        override fun sendStickyOrderedBroadcast(intent: Intent?, resultReceiver: BroadcastReceiver?, scheduler: Handler?, initialCode: Int, initialData: String?, initialExtras: Bundle?) {}
        override fun removeStickyBroadcast(intent: Intent?) {}
        override fun sendStickyBroadcastAsUser(intent: Intent?, user: UserHandle?) {}
        override fun sendStickyOrderedBroadcastAsUser(intent: Intent?, user: UserHandle?, resultReceiver: BroadcastReceiver?, scheduler: Handler?, initialCode: Int, initialData: String?, initialExtras: Bundle?) {}
        override fun removeStickyBroadcastAsUser(intent: Intent?, user: UserHandle?) {}
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? = null
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, flags: Int): Intent? = null
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, broadcastPermission: String?, scheduler: Handler?): Intent? = null
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, broadcastPermission: String?, scheduler: Handler?, flags: Int): Intent? = null
        override fun unregisterReceiver(receiver: BroadcastReceiver?) {}
        override fun startService(service: Intent?): ComponentName? = null
        override fun startForegroundService(service: Intent?): ComponentName? = null
        override fun stopService(service: Intent?) = false
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int) = false
        override fun unbindService(conn: ServiceConnection) {}
        override fun startInstrumentation(className: ComponentName, profileFile: String?, arguments: Bundle?) = false
        override fun getSystemService(name: String): Any? = null
        override fun getSystemServiceName(serviceClass: Class<*>): String? = null
        override fun checkPermission(permission: String, pid: Int, uid: Int) = PackageManager.PERMISSION_DENIED
        override fun checkCallingPermission(permission: String) = PackageManager.PERMISSION_DENIED
        override fun checkCallingOrSelfPermission(permission: String) = PackageManager.PERMISSION_DENIED
        override fun checkSelfPermission(permission: String) = PackageManager.PERMISSION_DENIED
        override fun enforcePermission(permission: String, pid: Int, uid: Int, message: String?) {}
        override fun enforceCallingPermission(permission: String, message: String?) {}
        override fun enforceCallingOrSelfPermission(permission: String, message: String?) {}
        override fun grantUriPermission(toPackage: String?, uri: Uri?, modeFlags: Int) {}
        override fun revokeUriPermission(uri: Uri?, modeFlags: Int) {}
        override fun revokeUriPermission(toPackage: String?, uri: Uri?, modeFlags: Int) {}
        override fun checkUriPermission(uri: Uri?, pid: Int, uid: Int, modeFlags: Int) = PackageManager.PERMISSION_DENIED
        override fun checkCallingUriPermission(uri: Uri?, modeFlags: Int) = PackageManager.PERMISSION_DENIED
        override fun checkCallingOrSelfUriPermission(uri: Uri?, modeFlags: Int) = PackageManager.PERMISSION_DENIED
        override fun checkUriPermission(uri: Uri?, readPermission: String?, writePermission: String?, pid: Int, uid: Int, modeFlags: Int) = PackageManager.PERMISSION_DENIED
        override fun enforceUriPermission(uri: Uri?, pid: Int, uid: Int, modeFlags: Int, message: String?) {}
        override fun enforceCallingUriPermission(uri: Uri?, modeFlags: Int, message: String?) {}
        override fun enforceCallingOrSelfUriPermission(uri: Uri?, modeFlags: Int, message: String?) {}
        override fun enforceUriPermission(uri: Uri?, readPermission: String?, writePermission: String?, pid: Int, uid: Int, modeFlags: Int, message: String?) {}
        override fun createPackageContext(packageName: String?, flags: Int): Context = this
        override fun createContextForSplit(splitName: String?): Context = this
        override fun createConfigurationContext(overrideConfiguration: Configuration): Context = this
        override fun createDisplayContext(display: Display): Context = this
        override fun createDeviceProtectedStorageContext(): Context = this
        override fun isDeviceProtectedStorage() = false
    }

    private class MemoryPrefs : SharedPreferences {
        private val data = ConcurrentHashMap<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clear = false
            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { pending[key] = values }
            override fun putInt(key: String, value: Int) = apply { pending[key] = value }
            override fun putLong(key: String, value: Long) = apply { pending[key] = value }
            override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
            override fun remove(key: String) = apply { pending[key] = null }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) data.clear()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }
}

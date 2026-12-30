package com.xingxuan.tv.install

import android.Manifest
import android.content.ActivityNotFoundException
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StrictMode
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.xingxuan.tv.R
import com.xingxuan.tv.data.Abi
import com.xingxuan.tv.data.ApkAsset
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.AppLocale
import com.xingxuan.tv.data.CatalogRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.security.MessageDigest

sealed interface InstallState {
    data object NotInstalled : InstallState
    data class Installed(val versionName: String, val versionCode: Long, val update: Boolean) : InstallState
    data class Downloading(
        val progress: Float,
        val bytes: Long,
        val total: Long,
        val bytesPerSec: Long = 0L,
        val indeterminate: Boolean = false,
    ) : InstallState
    data object Verifying : InstallState
    data object Installing : InstallState
    data class Incompatible(val reason: String) : InstallState
    data class Failed(val message: String) : InstallState
}

/** One-off things the UI must do on our behalf (they need an Activity). */
sealed interface InstallEvent {
    data class NeedsUnknownSourcesPermission(val intent: Intent, val app: AppEntry) : InstallEvent
    data class NeedsStoragePermission(val appId: String) : InstallEvent
    data class Message(val text: String) : InstallEvent
}

class InstallManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val catalog: CatalogRepository,
    private val scope: CoroutineScope,
    /** 星选 TV's own pending update (see SelfUpdater): installed through this same pipeline, not listed in the catalog. */
    private val self: StateFlow<AppEntry?>,
    private val analytics: com.xingxuan.tv.data.Analytics,
    private val onDownloadDone: (String) -> Unit = {},
) {
    private val pm: PackageManager = context.packageManager
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val apkDir = File(context.cacheDir, "apks").apply { mkdirs() }

    private fun str(@StringRes id: Int, vararg args: Any): String =
        AppLocale.localizedContext(context).getString(id, *args)

    private val _states = MutableStateFlow<Map<String, InstallState>>(emptyMap())
    val states: StateFlow<Map<String, InstallState>> = _states.asStateFlow()

    private val _events = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<InstallEvent> = _events

    private val jobs = mutableMapOf<String, Job>()
    private val sessionToApp = mutableMapOf<Int, String>()
    private val activeSessionByApp = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val pendingApks = java.util.concurrent.ConcurrentHashMap<String, File>()
    private val pendingStorageFallbacks = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val sessionWatchdogs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val awaitingConfirmationReturn = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val confirmReturnJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    @Volatile private var hostPaused = false

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        registerLocalReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == Intent.ACTION_PACKAGE_ADDED || i.action == Intent.ACTION_PACKAGE_REPLACED) {
                    cleanupStalePublicApks(forcePackage = i.data?.schemeSpecificPart)
                }
                refreshAll()
            }
        }, filter)
        scope.launch { catalog.catalog.collect { refreshAll() } }
        scope.launch { self.collect { refreshAll() } }
        scope.launch(Dispatchers.IO) { cleanupStalePublicApks() }
        // Session results come back through a receiver registered at runtime: some TV ROMs (Dangbei)
        // drop broadcasts aimed at manifest-declared receivers ("skip broadcast").
        registerLocalReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val app = i.getStringExtra(EXTRA_APP_ID) ?: return
                @Suppress("DEPRECATION")
                onSessionResult(
                    appId = app,
                    sessionId = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
                    status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
                    message = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                    confirm = i.getParcelableExtra(Intent.EXTRA_INTENT),
                )
            }
        }, IntentFilter(ACTION_INSTALL_RESULT))
    }

    /**
     * Avoid ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED) on API < 33: it enforces
     * `${packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` via PermissionChecker, which fails
     * with a fatal RuntimeException on some rooted / customized Android 9 TV boxes.
     */
    private fun registerLocalReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    // ---------------------------------------------------------------- package names & versions

    fun packageNameOf(app: AppEntry): String? = prefs.getString("pkg.${app.id}", null) ?: app.packageName

    /** Fast local PackageManager check used by UI sections (e.g. Hero filtering). */
    fun isInstalled(app: AppEntry): Boolean = installedInfo(app) != null

    private fun installedInfo(app: AppEntry): PackageInfo? {
        val pkg = packageNameOf(app) ?: return null
        return runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()
    }

    private fun PackageInfo.code(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else @Suppress("DEPRECATION") versionCode.toLong()

    /** Version code that belongs to the app's current release, when we know it (from the build script or a download). */
    private fun knownCodeFor(app: AppEntry): Long? {
        prefs.getLong("code.${app.id}.${app.release.tag}", -1L).takeIf { it > 0 }?.let { return it }
        return if (app.codeTag == null || app.codeTag == app.release.tag) app.versionCode else null
    }

    private fun baseState(app: AppEntry): InstallState {
        val info = installedInfo(app)
        if (info != null) {
            val installedCode = info.code()
            val known = knownCodeFor(app)
            val update = when {
                known != null -> installedCode < known
                // A release newer than the one we have a version code for: an update if they run that older build.
                app.versionCode != null -> installedCode <= app.versionCode
                else -> false
            }
            return InstallState.Installed(info.versionName ?: "", installedCode, update)
        }
        Abi.incompatibleReason(app)?.let { return InstallState.Incompatible(it) }
        return InstallState.NotInstalled
    }

    /** A catalog app, or our own update entry. */
    private fun appById(id: String): AppEntry? = catalog.catalog.value.app(id) ?: self.value?.takeIf { it.id == id }

    fun refreshAll() {
        val apps = catalog.catalog.value.apps + listOfNotNull(self.value)
        _states.update { old ->
            apps.associate { app ->
                val cur = old[app.id]
                val keepBusy = when (cur) {
                    is InstallState.Downloading, is InstallState.Verifying -> jobs[app.id]?.isActive == true
                    is InstallState.Installing -> activeSessionByApp.containsKey(app.id) || jobs[app.id]?.isActive == true
                    else -> false
                }
                app.id to if (keepBusy && cur != null) cur else baseState(app)
            }
        }
    }

    /** Called from MainActivity.onPause: pause handoff watchdogs while the system installer UI is in front. */
    fun onHostPause() {
        hostPaused = true
        sessionWatchdogs.values.forEach { it.cancel() }
        sessionWatchdogs.clear()
        confirmReturnJobs.values.forEach { it.cancel() }
        confirmReturnJobs.clear()
    }

    /**
     * Called from MainActivity.onResume:
     * - If we had handed off to a confirmation screen and the vendor ROM closed it without sending a final
     *   STATUS_FAILURE_ABORTED broadcast, wait briefly for any queued broadcast, then clear "Installing".
     * - Otherwise re-arm handoff watchdogs for active sessions still waiting to open.
     */
    fun onHostResume() {
        hostPaused = false
        for (appId in awaitingConfirmationReturn.toList()) {
            confirmReturnJobs.remove(appId)?.cancel()
            confirmReturnJobs[appId] = scope.launch {
                delay(CONFIRM_RETURN_GRACE_MS)
                if (hostPaused) return@launch
                if (awaitingConfirmationReturn.remove(appId)) {
                    val sid = activeSessionByApp[appId] ?: -1
                    abandonSession(sid, appId)
                    jobs.remove(appId)
                    pendingApks.remove(appId)
                    appById(appId)?.let { set(appId, baseState(it)) }
                }
            }
        }
        for ((appId, sid) in activeSessionByApp.entries) {
            if (appId !in awaitingConfirmationReturn) armSessionWatchdog(appId, sid)
        }
        refreshAll()
    }

    private fun set(id: String, s: InstallState) = _states.update { it + (id to s) }

    // ---------------------------------------------------------------- actions

    fun launchIntent(app: AppEntry): Intent? {
        val pkg = packageNameOf(app) ?: return null
        return (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun uninstallIntent(app: AppEntry): Intent? {
        val pkg = packageNameOf(app) ?: return null
        return Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * The per-app "install unknown apps" page. Some TV ROMs (e.g. Dangbei) drop it, while others
     * (e.g. Honor / Epson) expose a non-exported or signature-protected target that throws
     * SecurityException on launch, so keep the ordered fallback chain for runtime launch attempts.
     */
    private fun unknownSourcesCandidates(): List<Intent> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        }
        add(Intent(Settings.ACTION_SECURITY_SETTINGS))
        add(Intent(Settings.ACTION_SETTINGS))
    }.map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    private fun canLaunchDirectly(intent: Intent): Boolean {
        val info = pm.resolveActivity(intent, 0)?.activityInfo ?: return false
        return info.exported && info.permission == null
    }

    fun unknownSourcesIntent(): Intent {
        val candidates = unknownSourcesCandidates()
        return candidates.firstOrNull { canLaunchDirectly(it) }
            ?: candidates.firstOrNull { it.resolveActivity(pm) != null }
            ?: candidates.last()
    }

    /** Try the per-app permission page first, falling back to Security / Settings on SecurityException. */
    fun openUnknownSources(host: Context): Boolean {
        for (intent in unknownSourcesCandidates()) {
            try {
                host.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }

    val unknownSourcesIsDirect: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            canLaunchDirectly(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))

    fun cancel(app: AppEntry) {
        jobs.remove(app.id)?.cancel()
        cancelSessionTracking(app.id, abandon = true)
        pendingApks.remove(app.id)
        pendingStorageFallbacks.remove(app.id)
        apkDir.listFiles()?.filter { it.name.startsWith("${app.id}-") && it.name.endsWith(".part") }?.forEach { it.delete() }
        set(app.id, baseState(app))
    }

    /**
     * Called by the Activity after requesting [Manifest.permission.WRITE_EXTERNAL_STORAGE] on API <= 28
     * for legacy file:// installation (Issue #3: TCL Android 9 rejects content:// URIs).
     */
    fun onStoragePermissionResult(appId: String, granted: Boolean) {
        val isSelf = pendingStorageFallbacks.remove(appId) ?: return
        val app = appById(appId) ?: return
        val apk = pendingApks.remove(appId)
        if (apk == null || !apk.exists()) {
            set(appId, baseState(app))
            return
        }
        scope.launch(Dispatchers.IO) {
            launchSystemInstaller(
                app = app,
                apk = apk,
                isSelfUpdate = isSelf,
                preferFileUri = granted && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P,
                allowStoragePrompt = false,
            )
        }
    }

    private fun needsUnknownSourcesPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            !pm.canRequestPackageInstalls()
        } catch (e: SecurityException) {
            // Some vendor app-ops implementations throw SecurityException instead of returning false.
            Log.w(TAG, "canRequestPackageInstalls threw SecurityException", e)
            true
        }
    }

    fun install(app: AppEntry, bypassUnknownSources: Boolean = false) {
        if (jobs[app.id]?.isActive == true) return
        val slot = analytics.slotOf(app.id)
        if (bypassUnknownSources && !unknownSourcesIsDirect) {
            prefs.edit { putBoolean(KEY_UNKNOWN_SOURCES_BYPASS, true) }
        }
        val missingPerm = needsUnknownSourcesPermission()
        val shouldPromptPerm = missingPerm && (unknownSourcesIsDirect || (!bypassUnknownSources && !prefs.getBoolean(KEY_UNKNOWN_SOURCES_BYPASS, false)))
        if (shouldPromptPerm) {
            analytics.event(
                "install_fail",
                mapOf(
                    "app_id" to app.id,
                    "version" to app.release.tag,
                    "source_slot" to slot,
                    "error_type" to "permission",
                    "reason" to "needs_unknown_sources_permission",
                ),
            )
            _events.tryEmit(InstallEvent.NeedsUnknownSourcesPermission(unknownSourcesIntent(), app))
            return
        }
        val asset = Abi.pick(app.release.assets)
        if (asset == null) {
            val reason = Abi.incompatibleReason(app) ?: str(R.string.install_unsupported_device)
            analytics.event(
                "install_fail",
                mapOf(
                    "app_id" to app.id,
                    "version" to app.release.tag,
                    "source_slot" to slot,
                    "error_type" to "incompatible",
                    "reason" to reason,
                ),
            )
            set(app.id, InstallState.Incompatible(reason))
            return
        }
        val apkSource = apkSourceOf(asset.url)
        analytics.event(
            "install_start",
            mapOf(
                "app_id" to app.id,
                "update" to (installedInfo(app) != null),
                "version" to app.release.tag,
                "source_slot" to slot,
                "apk_source" to apkSource,
            ),
        )
        jobs[app.id] = scope.launch(Dispatchers.IO) {
            try {
                val t0 = SystemClock.elapsedRealtime()
                val apk = download(app, asset)
                val durationMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(0L)
                val bytes = apk.length().coerceAtLeast(0L)
                analytics.event(
                    "download_done",
                    mapOf(
                        "app_id" to app.id,
                        "version" to app.release.tag,
                        "source_slot" to slot,
                        "apk_source" to apkSource,
                        "duration_ms" to durationMs,
                        "bytes" to bytes,
                    ),
                )
                onDownloadDone(app.id)
                set(app.id, InstallState.Verifying)
                learnFromApk(app, apk)
                pendingApks[app.id] = apk
                if (app.packageName == context.packageName) {
                    installSelf(app, apk)
                } else if (preferLegacyFileUriInstaller() || needsUnknownSourcesPermission()) {
                    // Two cases that skip PackageInstaller sessions and open the system installer directly:
                    // 1. Legacy TV ROMs (Android 6–7 or TCL Android 8–9) requiring public Downloads + file://.
                    // 2. OEM TVs without a per-app unknown-sources screen (e.g. Xiaomi / Dangbei, Issue #5)
                    //    where canRequestPackageInstalls() stays false even after enabling the TV-wide switch;
                    //    matches GenTV ApkInstaller.install() (skip session, open verified system installer).
                    val legacy = preferLegacyFileUriInstaller()
                    launchSystemInstaller(
                        app = app,
                        apk = apk,
                        isSelfUpdate = false,
                        preferFileUri = legacy,
                        allowStoragePrompt = legacy,
                    )
                } else {
                    set(app.id, InstallState.Installing)
                    commitSession(app, apk)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "install ${app.id} failed", e)
                val reason = e.message ?: e.javaClass.simpleName
                analytics.event(
                    "install_fail",
                    mapOf(
                        "app_id" to app.id,
                        "version" to app.release.tag,
                        "source_slot" to slot,
                        "apk_source" to apkSource,
                        "error_type" to classifyError(reason),
                        "reason" to reason,
                    ),
                )
                set(app.id, InstallState.Failed(e.message ?: str(R.string.install_failed)))
                _events.tryEmit(InstallEvent.Message("${app.name}: ${e.message ?: str(R.string.install_failed)}"))
            }
        }
    }

    private suspend fun download(app: AppEntry, asset: ApkAsset): File {
        val out = File(apkDir, "${app.id}-${asset.sha256.take(12).ifEmpty { app.release.tag.filter { it.isLetterOrDigit() } }}.apk")
        if (out.exists() && out.length() > 0 && (asset.size <= 0L || out.length() == asset.size) && (asset.sha256.isEmpty() || sha256(out) == asset.sha256)) return out
        apkDir.listFiles()?.filter { it.name.startsWith("${app.id}-") }?.forEach { it.delete() }

        val part = File(out.path + ".part")
        val md = MessageDigest.getInstance("SHA-256")
        set(app.id, InstallState.Downloading(0f, 0L, asset.size, 0L, indeterminate = asset.size <= 0L))
        val noRedirectClient = http.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        val followClient = http.newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        // APK entry routes: healthy 3-tier API issuers (which serve directly or 302-issue signed dual-CDN URLs)
        val entryRoutes = com.xingxuan.tv.data.StoreEndpoints.apkEntryRoutes(asset.url)
        var lastError: Exception? = null
        outer@ for (entryUrl in entryRoutes) {
            try {
                when (val step = requestEntry(noRedirectClient, app, asset, entryUrl, part, md)) {
                    is EntryStep.Downloaded -> {
                        verifySha256(asset, part, md)
                        com.xingxuan.tv.data.StoreEndpoints.recordDlSuccess(entryUrl)
                        lastError = null
                        break@outer
                    }
                    is EntryStep.Redirect -> {
                        // Entry issuer succeeded in issuing a redirect; try signed dual-CDN pool preserving ?exp=&sig=.
                        com.xingxuan.tv.data.StoreEndpoints.recordApiSuccess(entryUrl)
                        val cdnRoutes = com.xingxuan.tv.data.StoreEndpoints.signedCdnRoutes(step.location)
                        if (cdnRoutes != null) {
                            for (cdnUrl in cdnRoutes) {
                                try {
                                    part.delete()
                                    md.reset()
                                    fetch(followClient, app, asset, cdnUrl, part, md)
                                    verifySha256(asset, part, md)
                                    com.xingxuan.tv.data.StoreEndpoints.recordDlSuccess(cdnUrl)
                                    lastError = null
                                    break@outer
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    part.delete()
                                    com.xingxuan.tv.data.StoreEndpoints.recordDlFailure(cdnUrl)
                                    Log.w(TAG, "signed CDN download via $cdnUrl failed: $e")
                                    lastError = e
                                }
                            }
                        } else {
                            part.delete()
                            md.reset()
                            fetch(followClient, app, asset, step.location, part, md)
                            verifySha256(asset, part, md)
                            com.xingxuan.tv.data.StoreEndpoints.recordDlSuccess(entryUrl)
                            lastError = null
                            break@outer
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                part.delete()
                com.xingxuan.tv.data.StoreEndpoints.recordDlFailure(entryUrl)
                Log.w(TAG, "download via $entryUrl failed: $e")
                lastError = e
            }
        }
        lastError?.let {
            if (it.message?.contains("SHA-256", ignoreCase = true) == true) throw it
            throw IllegalStateException(str(R.string.install_server_unreachable))
        }
        if (!part.renameTo(out)) throw IllegalStateException(str(R.string.install_save_failed))
        return out
    }

    private sealed interface EntryStep {
        data object Downloaded : EntryStep
        data class Redirect(val location: String) : EntryStep
    }

    private fun verifySha256(asset: ApkAsset, part: File, md: MessageDigest) {
        val digest = md.digest().joinToString("") { "%02x".format(it) }
        if (asset.sha256.isNotEmpty() && !digest.equals(asset.sha256, ignoreCase = true)) {
            part.delete()
            throw IllegalStateException(str(R.string.install_sha256_mismatch))
        }
    }

    private fun buildDownloadRequest(url: String): Request =
        Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 Chrome/126.0.0.0")
            .build()

    private suspend fun requestEntry(
        client: OkHttpClient,
        app: AppEntry,
        asset: ApkAsset,
        entryUrl: String,
        part: File,
        md: MessageDigest,
    ): EntryStep {
        part.delete()
        md.reset()
        val call = client.newCall(buildDownloadRequest(entryUrl))
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { r ->
                if (r.code in setOf(301, 302, 303, 307, 308)) {
                    val rawLoc = r.header("Location")?.trim().orEmpty()
                    if (rawLoc.isEmpty()) throw IllegalStateException("HTTP ${r.code} missing Location")
                    val resolved = entryUrl.toHttpUrlOrNull()?.resolve(rawLoc)?.toString()
                        ?: r.request.url.resolve(rawLoc)?.toString()
                        ?: rawLoc
                    return EntryStep.Redirect(resolved)
                }
                streamResponse(r, app, asset, part, md)
                return EntryStep.Downloaded
            }
        } finally {
            handle?.dispose()
        }
    }

    private suspend fun fetch(client: OkHttpClient, app: AppEntry, asset: ApkAsset, url: String, part: File, md: MessageDigest) {
        val call = client.newCall(buildDownloadRequest(url))
        // Cancelling the install job must also abort the socket read.
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { r -> streamResponse(r, app, asset, part, md) }
        } finally {
            handle?.dispose()
        }
    }

    private suspend fun streamResponse(r: Response, app: AppEntry, asset: ApkAsset, part: File, md: MessageDigest) {
        if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
        val total = r.body.contentLength().takeIf { it > 0 } ?: asset.size
        val knownTotal = total > 0L
        set(app.id, InstallState.Downloading(0f, 0L, if (knownTotal) total else 0L, 0L, indeterminate = !knownTotal))
        r.body.byteStream().use { input ->
            part.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastEmit = System.nanoTime()
                var lastBytes = 0L
                var emaSpeed = 0.0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    md.update(buf, 0, n)
                    done += n
                    val now = System.nanoTime()
                    val dtNs = now - lastEmit
                    // ~6 updates a second paired with smooth Compose interpolation keeps motion silky with low CPU overhead.
                    if (dtNs >= 160_000_000L) {
                        val instSpeed = (done - lastBytes) * 1_000_000_000.0 / dtNs
                        emaSpeed = if (emaSpeed <= 0.0) instSpeed else emaSpeed * 0.65 + instSpeed * 0.35
                        lastEmit = now
                        lastBytes = done
                        val frac = if (knownTotal) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                        val reportedTotal = if (knownTotal) maxOf(total, done) else 0L
                        set(app.id, InstallState.Downloading(frac, done, reportedTotal, emaSpeed.toLong(), indeterminate = !knownTotal))
                    }
                }
                if (done == 0L || (knownTotal && done != total)) throw IllegalStateException(str(R.string.install_download_incomplete))
                set(app.id, InstallState.Downloading(1f, done, done, emaSpeed.toLong(), indeterminate = false))
            }
        }
        set(app.id, InstallState.Verifying)
    }

    private fun learnFromApk(app: AppEntry, apk: File) {
        val info = pm.getPackageArchiveInfo(apk.path, 0) ?: throw IllegalStateException(str(R.string.install_apk_corrupt))
        prefs.edit {
            putString("pkg.${app.id}", info.packageName)
            putLong("code.${app.id}.${app.release.tag}", info.code())
        }
        val installed = runCatching { pm.getPackageInfo(info.packageName, 0) }.getOrNull() ?: return
        if (installed.code() > info.code()) {
            throw IllegalStateException(str(R.string.install_downgrade_blocked, installed.versionName ?: ""))
        }
        // Catch a key change here, with a clear message, instead of a bare failure from the system installer.
        val have = signatures(installed.packageName, null)
        val got = signatures(null, apk)
        if (have != null && got != null && have != got) {
            throw IllegalStateException(str(R.string.install_sig_conflict_local))
        }
    }

    /** Signing certificates (hex) of an installed package or of an APK file; null when they can't be read. */
    @Suppress("DEPRECATION")
    private fun signatures(pkg: String?, apk: File?): Set<String>? = runCatching {
        val info = if (pkg != null) pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        else pm.getPackageArchiveInfo(apk!!.path, PackageManager.GET_SIGNATURES)
        info?.signatures?.takeIf { it.isNotEmpty() }?.map { it.toCharsString() }?.toSet()
    }.getOrNull()

    private fun commitSession(app: AppEntry, apk: File) {
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(apk.length())
            prefs.getString("pkg.${app.id}", null)?.let { setAppPackageName(it) }
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        var id = -1
        var committed = false
        try {
            id = installer.createSession(params)
            synchronized(sessionToApp) { sessionToApp[id] = app.id }
            activeSessionByApp[app.id] = id
            awaitingConfirmationReturn.remove(app.id)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                    session.fsync(out)
                }
                val intent = Intent(ACTION_INSTALL_RESULT).setPackage(context.packageName).putExtra(EXTRA_APP_ID, app.id)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(context, id, intent, flags)
                session.commit(pi.intentSender)
                committed = true
            }
            if (!hostPaused) armSessionWatchdog(app.id, id)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (!committed && id >= 0) abandonSession(id, app.id)
            Log.w(TAG, "commitSession failed for ${app.id}, falling back to system installer", e)
            launchSystemInstaller(
                app = app,
                apk = apk,
                isSelfUpdate = false,
                preferFileUri = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P,
                allowStoragePrompt = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P,
            )
        }
    }

    private fun armSessionWatchdog(appId: String, sessionId: Int) {
        sessionWatchdogs.remove(appId)?.cancel()
        sessionWatchdogs[appId] = scope.launch {
            delay(SESSION_HANDOFF_TIMEOUT_MS)
            if (hostPaused) return@launch
            if (activeSessionByApp[appId] != sessionId) return@launch
            val app = appById(appId) ?: return@launch
            Log.w(TAG, "PackageInstaller session $sessionId for $appId timed out waiting for handoff; falling back")
            fallbackFromSession(app, sessionId, "session_handoff_timeout")
        }
    }

    private fun cancelSessionTracking(appId: String, abandon: Boolean) {
        sessionWatchdogs.remove(appId)?.cancel()
        confirmReturnJobs.remove(appId)?.cancel()
        awaitingConfirmationReturn.remove(appId)
        val sid = activeSessionByApp.remove(appId) ?: -1
        if (abandon && sid >= 0) abandonSession(sid, appId)
    }

    /**
     * Our own update goes through the system installer's screen rather than a session: installing over ourselves
     * ends this process, and only that screen's 「打开」 brings 星选 TV back (Dangbei drops MY_PACKAGE_REPLACED for
     * manifest receivers). Backing out of it leaves the update offered as before.
     */
    private fun installSelf(app: AppEntry, apk: File) {
        analytics.event("self_update_install", mapOf("version" to app.release.tag))
        launchSystemInstaller(
            app = app,
            apk = apk,
            isSelfUpdate = true,
            preferFileUri = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && (preferLegacyFileUriInstaller() || hasLegacyStoragePermission()),
            allowStoragePrompt = preferLegacyFileUriInstaller(),
        )
    }

    /**
     * Launches the platform package installer Activity directly.
     * On API <= 28 when [preferFileUri] is requested (e.g. TCL Android 9 / fallback after session failure),
     * stages the APK in public Downloads and hands over a `file://` URI while temporarily relaxing
     * StrictMode's FileUriExposure check. On Android 10+ (API 29+) or when storage permission is unavailable,
     * uses FileProvider `content://`.
     */
    private fun launchSystemInstaller(
        app: AppEntry,
        apk: File,
        isSelfUpdate: Boolean,
        preferFileUri: Boolean,
        allowStoragePrompt: Boolean,
    ) {
        if (preferFileUri && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !hasLegacyStoragePermission()) {
            if (allowStoragePrompt) {
                pendingApks[app.id] = apk
                pendingStorageFallbacks[app.id] = isSelfUpdate
                jobs.remove(app.id)
                set(app.id, baseState(app))
                _events.tryEmit(InstallEvent.NeedsStoragePermission(app.id))
                return
            }
        }

        val stagedPublicApk = if (preferFileUri && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && hasLegacyStoragePermission()) {
            stageApkToPublicDownloads(app, apk)
        } else {
            null
        }

        val launched = when {
            stagedPublicApk != null -> startFileUriInstaller(stagedPublicApk) || startContentUriInstaller(apk)
            Build.VERSION.SDK_INT < Build.VERSION_CODES.N -> startLegacyAndroid6FileUriInstaller(app, apk) || startContentUriInstaller(apk)
            else -> startContentUriInstaller(apk)
        }

        jobs.remove(app.id)
        pendingApks.remove(app.id)
        if (launched) {
            // System installer Activity does not report back to ACTION_INSTALL_RESULT;
            // reset to baseState so UI never sticks on "Installing" if the user backs out,
            // while ACTION_PACKAGE_ADDED / onResume refreshes to Installed upon completion.
            set(app.id, baseState(app))
        } else {
            val text = str(R.string.install_system_unavailable)
            set(app.id, InstallState.Failed(text))
            _events.tryEmit(InstallEvent.Message("${app.name}: $text"))
            analytics.event(
                "install_fail",
                mapOf(
                    "app_id" to app.id,
                    "version" to app.release.tag,
                    "source_slot" to analytics.slotOf(app.id),
                    "error_type" to "system_installer",
                    "reason" to "system_installer_unavailable",
                ),
            )
        }
    }

    private fun startContentUriInstaller(apk: File): Boolean {
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        }.getOrNull() ?: return false
        return startVerifiedSystemInstaller(uri, grantReadPermission = true)
    }

    private fun startFileUriInstaller(publicApk: File): Boolean {
        val uri = Uri.fromFile(publicApk)
        return allowingFileUriExposure { startVerifiedSystemInstaller(uri, grantReadPermission = false) }
    }

    /**
     * Android 6.0 (API 23) installers cannot open content:// URIs; if public Downloads was unavailable
     * (e.g. storage permission denied), fall back to app external files dir (no permission needed on API 19+)
     * or world-readable private cache file.
     */
    private fun startLegacyAndroid6FileUriInstaller(app: AppEntry, apk: File): Boolean {
        val externalCopy = runCatching {
            val ext = context.getExternalFilesDir("install") ?: return@runCatching null
            if (!ext.exists() && !ext.mkdirs()) return@runCatching null
            val target = File(ext, "${app.id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "app" }}.apk")
            apk.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output, 256 * 1024) } }
            target.setReadable(true, false)
            target
        }.getOrNull()
        if (externalCopy != null && startFileUriInstaller(externalCopy)) return true
        val readablePrivate = runCatching {
            val file = apk.canonicalFile
            val root = context.filesDir.parentFile?.canonicalPath
            if (root != null && file.path.startsWith(root + File.separator)) {
                var dir = file.parentFile
                while (dir != null && dir.path != root) {
                    dir.setExecutable(true, false)
                    dir = dir.parentFile
                }
            }
            file.setReadable(true, false)
            file
        }.getOrNull()
        return readablePrivate != null && startFileUriInstaller(readablePrivate)
    }

    private data class InstallerCandidate(
        val packageName: String,
        val className: String,
        val system: Boolean,
        val privileged: Boolean,
        val view: Boolean,
    )

    /**
     * Modeled after GenTV's InstallScreenRoutes:
     * 1. Prefer verified system installers (packages that declare ACTION_INSTALL_PACKAGE) with ACTION_VIEW first
     *    for vendor compatibility, then ACTION_INSTALL_PACKAGE — avoids accidentally opening third-party file managers.
     * 2. Fall back to privileged system VIEW handlers holding INSTALL_PACKAGES.
     * 3. Finally fall back to implicit ACTION_INSTALL_PACKAGE (never blind implicit ACTION_VIEW).
     */
    @Suppress("DEPRECATION")
    private fun startVerifiedSystemInstaller(uri: Uri, grantReadPermission: Boolean): Boolean {
        val candidates = mutableListOf<InstallerCandidate>()
        for (view in listOf(true, false)) {
            val probe = buildSystemInstallerIntent(uri, view, grantReadPermission)
            runCatching {
                for (ri in pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)) {
                    val ai = ri.activityInfo ?: continue
                    val appInfo = ai.applicationInfo ?: continue
                    if (!ai.exported || !ai.enabled) continue
                    val pkg = ai.packageName
                    val isSystem = (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                    val isPrivileged = pm.checkPermission("android.permission.INSTALL_PACKAGES", pkg) == PackageManager.PERMISSION_GRANTED
                    candidates.add(InstallerCandidate(pkg, ai.name, isSystem, isPrivileged, view))
                }
            }
        }
        val declaredInstallers = candidates.filter { it.system && !it.view }.map { it.packageName }.toSet()
        val ordered = buildList {
            for (view in listOf(true, false)) {
                candidates.filterTo(this) { it.system && it.view == view && it.packageName in declaredInstallers }
            }
            candidates.filterTo(this) { it.system && it.view && it.privileged && it.packageName !in declaredInstallers }
        }
        for (c in ordered) {
            val explicit = buildSystemInstallerIntent(uri, c.view, grantReadPermission)
                .setComponent(ComponentName(c.packageName, c.className))
            if (runCatching { context.startActivity(explicit) }.isSuccess) {
                Log.i(TAG, "launched system installer ${explicit.action} -> ${c.packageName}/${c.className} (${uri.scheme})")
                return true
            }
        }
        // Fallback when package visibility hides components: semantic ACTION_INSTALL_PACKAGE only.
        val implicit = buildSystemInstallerIntent(uri, view = false, grantReadPermission = grantReadPermission)
        return runCatching { context.startActivity(implicit) }.isSuccess
    }

    @Suppress("DEPRECATION")
    private fun buildSystemInstallerIntent(uri: Uri, view: Boolean, grantReadPermission: Boolean): Intent {
        val baseFlags = Intent.FLAG_ACTIVITY_NEW_TASK or if (grantReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0
        return Intent(if (view) Intent.ACTION_VIEW else Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, APK_MIME)
            .addFlags(baseFlags)
            .apply {
                if (uri.scheme == "content") clipData = ClipData.newRawUri("apk", uri)
                if (!view) putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, context.packageName)
            }
    }

    private inline fun <T> allowingFileUriExposure(block: () -> T): T {
        val previous = StrictMode.getVmPolicy()
        StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
        return try {
            block()
        } finally {
            StrictMode.setVmPolicy(previous)
        }
    }

    private fun hasLegacyStoragePermission(): Boolean =
        Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun publicApkDir(): File? {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return null
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) ?: return null
        val dir = File(downloads, PUBLIC_APK_SUBDIR)
        return if (dir.exists() || dir.mkdirs()) dir else null
    }

    private fun stageApkToPublicDownloads(app: AppEntry, apk: File): File? = runCatching {
        val dir = publicApkDir() ?: return null
        val safeId = app.id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "app" }
        // Remove previous staged copies for this app before writing the new one.
        dir.listFiles()?.filter { it.name.startsWith("$safeId-") && it.name.endsWith(".apk") }?.forEach { it.delete() }
        val target = File(dir, "$safeId-${apk.name.substringAfterLast('-').ifEmpty { "install.apk" }}")
        val tmp = File(dir, "${target.name}.tmp")
        apk.inputStream().use { input -> tmp.outputStream().use { output -> input.copyTo(output, 256 * 1024) } }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.delete()
            return null
        }
        target.setReadable(true, false)
        target
    }.onFailure { Log.w(TAG, "stageApkToPublicDownloads failed for ${app.id}", it) }.getOrNull()

    private fun cleanupStalePublicApks(forcePackage: String? = null) {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P || !hasLegacyStoragePermission()) return
        runCatching {
            val dir = publicApkDir() ?: return
            val cutoff = System.currentTimeMillis() - PUBLIC_APK_MAX_AGE_MS
            dir.listFiles()?.forEach { f ->
                val isStale = f.lastModified() < cutoff || f.name.endsWith(".tmp")
                val matchesInstalled = forcePackage != null && f.name.endsWith(".apk") &&
                    runCatching { pm.getPackageArchiveInfo(f.path, 0)?.packageName == forcePackage }.getOrDefault(false)
                if (isStale || matchesInstalled) f.delete()
            }
        }
    }

    private fun abandonSession(sessionId: Int, appId: String) {
        sessionWatchdogs.remove(appId)?.cancel()
        confirmReturnJobs.remove(appId)?.cancel()
        awaitingConfirmationReturn.remove(appId)
        activeSessionByApp.remove(appId)
        val ids = mutableListOf<Int>()
        if (sessionId > 0) ids.add(sessionId)
        synchronized(sessionToApp) {
            val it = sessionToApp.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (e.key == sessionId || e.value == appId) {
                    if (e.key > 0 && e.key !in ids) ids.add(e.key)
                    it.remove()
                }
            }
        }
        ids.forEach { sid -> runCatching { pm.packageInstaller.abandonSession(sid) } }
    }

    private fun fallbackFromSession(app: AppEntry, sessionId: Int, reason: String) {
        abandonSession(sessionId, app.id)
        val apk = pendingApks[app.id]
        if (apk == null || !apk.exists()) {
            jobs.remove(app.id)
            val text = str(R.string.install_confirm_unavailable)
            set(app.id, InstallState.Failed(text))
            _events.tryEmit(InstallEvent.Message("${app.name}: $text"))
            analytics.event(
                "install_fail",
                mapOf(
                    "app_id" to app.id,
                    "version" to app.release.tag,
                    "source_slot" to analytics.slotOf(app.id),
                    "error_type" to "system_installer",
                    "reason" to reason,
                ),
            )
            return
        }
        Log.i(TAG, "falling back from PackageInstaller session to system installer for ${app.id}: $reason")
        scope.launch(Dispatchers.IO) {
            launchSystemInstaller(
                app = app,
                apk = apk,
                isSelfUpdate = false,
                preferFileUri = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P,
                allowStoragePrompt = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P,
            )
        }
    }

    /** Called by the runtime install result receiver. */
    internal fun onSessionResult(appId: String, sessionId: Int, status: Int, message: String?, confirm: Intent?) {
        val app = appById(appId) ?: return
        val expectedSession = activeSessionByApp[appId]
        // Ignore stale broadcasts from sessions that were already abandoned or fell back to the system installer.
        if (expectedSession != null && sessionId > 0 && expectedSession != sessionId) return
        if (expectedSession == null && status != PackageInstaller.STATUS_SUCCESS) return

        sessionWatchdogs.remove(appId)?.cancel()
        confirmReturnJobs.remove(appId)?.cancel()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Issue #2: Some TV ROMs (e.g. Xiaomi MiTVPackageInstallerP on Android 14) strip
                // CONFIRM_INSTALL from com.android.packageinstaller; resolveActivity returns null
                // and startActivity fails with result -91. Detect and fall back to verified system installer.
                val confirmIntent = confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val resolvable = confirmIntent != null && pm.resolveActivity(confirmIntent, 0) != null
                if (!resolvable || runCatching { context.startActivity(confirmIntent) }.isFailure) {
                    fallbackFromSession(app, sessionId, "confirm_install_unavailable")
                } else {
                    awaitingConfirmationReturn.add(appId)
                    if (!hostPaused && sessionId > 0) armSessionWatchdog(appId, sessionId)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                abandonSession(sessionId, appId)
                jobs.remove(appId)
                pendingApks.remove(appId)
                apkDir.listFiles()?.filter { it.name.startsWith("$appId-") }?.forEach { it.delete() }
                set(appId, baseState(app))
                _events.tryEmit(InstallEvent.Message(str(R.string.install_success_toast, app.name)))
                analytics.event(
                    "install_success",
                    mapOf(
                        "app_id" to appId,
                        "version" to app.release.tag,
                        "source_slot" to analytics.slotOf(appId),
                    ),
                )
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                abandonSession(sessionId, appId)
                jobs.remove(appId)
                pendingApks.remove(appId)
                set(appId, baseState(app))
            }
            else -> {
                // Vendors that block or break PackageInstaller sessions (STATUS_FAILURE / STATUS_FAILURE_BLOCKED,
                // or STATUS_FAILURE_INVALID on API <= 28) can still succeed via the system installer screen.
                val retryOnScreen = status == PackageInstaller.STATUS_FAILURE ||
                    status == PackageInstaller.STATUS_FAILURE_BLOCKED ||
                    (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && status == PackageInstaller.STATUS_FAILURE_INVALID)
                if (retryOnScreen && pendingApks[appId]?.exists() == true) {
                    fallbackFromSession(app, sessionId, "session_failure_$status")
                    return
                }
                abandonSession(sessionId, appId)
                jobs.remove(appId)
                pendingApks.remove(appId)
                val (errType, text) = when (status) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "signature_conflict" to str(R.string.install_sig_conflict)
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "incompatible" to str(R.string.install_incompatible_version)
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "storage" to str(R.string.install_no_storage)
                    else -> "system_installer" to (message ?: str(R.string.install_failed))
                }
                set(appId, InstallState.Failed(text))
                _events.tryEmit(InstallEvent.Message("${app.name}: $text"))
                analytics.event(
                    "install_fail",
                    mapOf(
                        "app_id" to appId,
                        "version" to app.release.tag,
                        "source_slot" to analytics.slotOf(appId),
                        "error_type" to errType,
                        "reason" to text,
                    ),
                )
            }
        }
    }

    private fun apkSourceOf(url: String): String =
        if (com.xingxuan.tv.data.StoreEndpoints.isManagedStoreUrl(url)) "tvbee_store" else "external_net"

    private fun classifyError(msg: String?): String {
        val m = msg.orEmpty().lowercase()
        return when {
            "sha-256" in m || "校验" in m || "verification" in m -> "sha256"
            "无法连接" in m || "http " in m || "下载不完整" in m || "timeout" in m || "connect" in m || "reach" in m || "incomplete" in m -> "network"
            "签名" in m || "signature" in m -> "signature_conflict"
            "降级" in m || "newer version" in m -> "downgrade"
            "损坏" in m || "corrupt" in m -> "corrupt"
            "保存" in m || "存储" in m || "storage" in m || "save" in m -> "storage"
            "不支持" in m || "unsupported" in m || "incompatible" in m -> "incompatible"
            else -> "unknown"
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "Install"
        private const val APK_MIME = "application/vnd.android.package-archive"
        private const val PUBLIC_APK_SUBDIR = "TVBee"
        private const val PUBLIC_APK_MAX_AGE_MS = 60L * 60 * 1000
        private const val SESSION_HANDOFF_TIMEOUT_MS = 15_000L
        private const val CONFIRM_RETURN_GRACE_MS = 600L
        private const val KEY_UNKNOWN_SOURCES_BYPASS = "unknown_sources_bypass_global"
        const val PREFS = "install"
        const val EXTRA_APP_ID = "app_id"
        const val ACTION_INSTALL_RESULT = "com.xingxuan.tv.INSTALL_RESULT"

        /**
         * Devices on Android 6.0–7.1 (API < 26), or Android 8–9 TVs whose system installer rejects
         * content:// / PackageInstaller sessions (Issue #3: TCL tcl_m7642), use public Downloads + file://.
         */
        internal fun preferLegacyFileUriInstaller(
            sdkInt: Int = Build.VERSION.SDK_INT,
            manufacturer: String = Build.MANUFACTURER.orEmpty(),
            brand: String = Build.BRAND.orEmpty(),
            device: String = Build.DEVICE.orEmpty(),
            model: String = Build.MODEL.orEmpty(),
        ): Boolean {
            if (sdkInt < Build.VERSION_CODES.O) return true
            if (sdkInt > Build.VERSION_CODES.P) return false
            val sig = "$manufacturer $brand $device $model".lowercase()
            return "tcl" in sig || "ffalcon" in sig
        }
    }
}

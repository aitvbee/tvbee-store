package com.xingxuan.tv.ghcp

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.util.Log
import androidx.core.content.edit
import com.xingxuan.tv.XingXuanApp
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * GenTV home-content endpoint (GHCP 1, "Gen 扩展").
 *
 * GenTV binds this service while TVBee市场's icon is focused in its first row and sends REQUEST (what = 1);
 * we reply on a dedicated worker thread with one complete SNAPSHOT (what = 2) built from the bundled/synced
 * catalog, download stats, and live install states (`media_grid` when the host advertises `mediaGrid`, else
 * `media_row`). Answering never blocks on the network; afterwards the signed remote catalog and download stats
 * are refreshed in the background at most once every 6 hours.
 */
class GenHomeService : Service() {
    private lateinit var worker: HandlerThread
    private lateinit var endpoint: Messenger

    private data class RequestSpec(
        val layoutLevel: Int,
        val layoutWidthDp: Int,
        val layoutHeightDp: Int,
        val mediaGrid: Boolean,
    ) {
        val cacheKey: String
            get() = when {
                layoutLevel >= GenHomeLayout.LEVEL -> "layout-l${GenHomeLayout.LEVEL}-${bucket(layoutWidthDp)}x${bucket(layoutHeightDp)}"
                mediaGrid -> "grid"
                else -> "row"
            }

        private fun bucket(dp: Int): Int = if (dp <= 0) 0 else (dp / 20) * 20
    }

    private fun saved(spec: RequestSpec) =
        File(filesDir, "gen-home-${TileProvider.VERSION}-${spec.cacheKey}.json")

    override fun onCreate() {
        super.onCreate()
        worker = HandlerThread("gen-home").apply { start() }
        endpoint = Messenger(Handler(worker.looper) { request -> handle(request); true })
    }

    private fun handle(request: Message) {
        if (request.what != REQUEST) return
        val reply = request.replyTo ?: return
        // Verify host identity via kernel-supplied sendingUid, never via self-reported bundle fields.
        val callers = packageManager.getPackagesForUid(request.sendingUid)
        if (callers == null || GenHomeContent.HOST_PACKAGE !in callers) return
        try {
            val data = request.data
            if (data.getInt("protocolMajor", 0) != 1) return
            val spec = RequestSpec(
                layoutLevel = data.getInt("layout", 0),
                layoutWidthDp = data.getInt("layoutWidthDp", 0),
                layoutHeightDp = data.getInt("layoutHeightDp", 0),
                mediaGrid = data.getBoolean("mediaGrid", false),
            )
            for (prefix in GenHomeContent.coverPrefixes) {
                runCatching {
                    grantUriPermission(
                        GenHomeContent.HOST_PACKAGE,
                        prefix,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                    )
                }
            }
            if (!built) {
                val last = runCatching { saved(spec).readText() }.getOrNull()
                if (!last.isNullOrEmpty()) {
                    send(reply, request.arg1, last)
                    build(spec)
                    refreshLater()
                    return
                }
            }
            send(reply, request.arg1, build(spec))
            refreshLater()
        } catch (e: Exception) {
            Log.w(TAG, "snapshot failed: ${e.javaClass.simpleName}")
        }
    }

    /** Build a fresh snapshot from the current catalog, stats, and installed packages; cache for next cold start. */
    private fun build(spec: RequestSpec): String {
        val app = application as XingXuanApp
        app.installs.refreshAll()
        val json = GenHomeContent.snapshot(
            catalog = app.catalog.catalog.value,
            states = app.installs.states.value,
            grid = spec.mediaGrid,
            layoutLevel = spec.layoutLevel,
            layoutWidthDp = spec.layoutWidthDp,
            layoutHeightDp = spec.layoutHeightDp,
            stats = app.stats.counts.value,
        ).toString()
        built = true
        val target = saved(spec)
        if (runCatching { target.readText() }.getOrNull() != json) {
            runCatching {
                val current = "gen-home-${TileProvider.VERSION}-"
                filesDir.listFiles { f -> f.name.startsWith("gen-home-v") && !f.name.startsWith(current) }
                    ?.forEach { it.delete() }
                val tmp = File(filesDir, target.name + ".tmp")
                tmp.writeText(json)
                tmp.renameTo(target)
            }
        }
        return json
    }

    /**
     * After answering, bring the signed CDN catalog and download stats up to date in the background
     * (at most once every 6 hours). Never sends INVALIDATE so the visible desktop grid stays rock-steady.
     */
    private fun refreshLater() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_SYNC, 0L)
        if (now - last < SYNC_INTERVAL_MS) return
        prefs.edit { putLong(KEY_LAST_SYNC, now) }
        val app = application as XingXuanApp
        app.scope.launch {
            runCatching { app.catalog.fetchRemote() }
            runCatching { app.stats.fetchRemote() }
        }
    }

    private fun send(reply: Messenger, token: Int, snapshot: String) {
        reply.send(
            Message.obtain(null, SNAPSHOT).apply {
                arg1 = token
                data = Bundle().apply { putString("snapshot", snapshot) }
            },
        )
    }

    override fun onBind(intent: Intent): IBinder = endpoint.binder

    override fun onDestroy() {
        worker.quitSafely()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "GenHome"
        const val REQUEST = 1
        const val SNAPSHOT = 2
        const val PREFS = "ghcp_sync"
        const val KEY_LAST_SYNC = "last_sync_ms"
        val SYNC_INTERVAL_MS = TimeUnit.HOURS.toMillis(6)

        @Volatile var built = false
    }
}

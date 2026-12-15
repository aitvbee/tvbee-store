package com.xingxuan.tv.ghcp

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.util.Log
import com.xingxuan.tv.XingXuanApp
import kotlinx.coroutines.launch
import java.io.File

/**
 * GenTV home-content endpoint (GHCP 1, "Gen 扩展").
 *
 * GenTV binds this service while 星选 TV's icon is focused in its first row and sends REQUEST (what = 1); we answer
 * with one complete SNAPSHOT (what = 2) built from the bundled/live catalog and the local install states: a
 * `media_grid` when the host advertises `mediaGrid`, otherwise a `media_row`. Answering never touches the network;
 * afterwards the catalog's stars and releases are refreshed in the background, at most every 12 hours.
 *
 * The host waits about a second (plus one retry) and a TV box often has to start our process first. So the first
 * request in a new process is answered at once with the last snapshot we built (kept per build and layout), and a
 * fresh one is computed straight after for the following requests. No INVALIDATE is sent when the two differ: that
 * would make GenTV blank and reload the cards; its own TTL refresh and the next focus pick the change up.
 */
class GenHomeService : Service() {
    private lateinit var worker: HandlerThread
    private lateinit var endpoint: Messenger
    // Saved snapshots point at cover URIs of one build and design.
    private fun saved(grid: Boolean) = File(filesDir, "gen-home-${TileProvider.VERSION}-${if (grid) "grid" else "row"}.json")

    override fun onCreate() {
        super.onCreate()
        worker = HandlerThread("gen-home").apply { start() }
        endpoint = Messenger(Handler(worker.looper) { request -> handle(request); true })
    }

    private fun handle(request: Message) {
        if (request.what != REQUEST) return
        val reply = request.replyTo ?: return
        // The sending UID is filled in by Android; a package name inside the request would prove nothing.
        val callers = packageManager.getPackagesForUid(request.sendingUid)
        if (callers == null || GenHomeContent.HOST_PACKAGE !in callers) return
        try {
            if (request.data.getInt("protocolMajor", 0) != 1) return
            val grid = request.data.getBoolean("mediaGrid", false)
            // The cover provider isn't exported: let GenTV (and only GenTV) read the covers.
            for (prefix in GenHomeContent.coverPrefixes) grantUriPermission(
                GenHomeContent.HOST_PACKAGE, prefix,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
            if (!built) {
                val last = runCatching { saved(grid).readText() }.getOrNull()
                if (!last.isNullOrEmpty()) {
                    send(reply, request.arg1, last)
                    build(grid)
                    refreshLater()
                    return
                }
            }
            send(reply, request.arg1, build(grid))
            refreshLater()
        } catch (e: Exception) {
            // The host times out on its own and falls back to the app name. Log the type only, never the snapshot.
            Log.w(TAG, "snapshot failed: ${e.javaClass.simpleName}")
        }
    }

    /** A fresh snapshot from the catalog and the packages installed right now; saved for the next cold start. */
    private fun build(grid: Boolean): String {
        val app = application as XingXuanApp
        app.installs.refreshAll()
        val json = GenHomeContent.snapshot(app.catalog.catalog.value, app.installs.states.value, grid).toString()
        built = true
        val saved = saved(grid)
        if (runCatching { saved.readText() }.getOrNull() != json) {
            runCatching {
                // Older builds' files point at cover URIs of their own version: drop them.
                val current = "gen-home-${TileProvider.VERSION}-"
                filesDir.listFiles { f -> f.name.startsWith("gen-home-v") && !f.name.startsWith(current) }?.forEach { it.delete() }
                val tmp = File(filesDir, saved.name + ".tmp")
                tmp.writeText(json)
                tmp.renameTo(saved)
            }
        }
        return json
    }

    /**
     * After answering, bring stars and releases up to date in the background (at most every 12 hours, the same
     * limit as opening 星选). The next request shows the result; no INVALIDATE, which would blank the cards.
     */
    private fun refreshLater() {
        val app = application as XingXuanApp
        app.scope.launch { runCatching { app.catalog.refresh() } }
    }

    private fun send(reply: Messenger, token: Int, snapshot: String) {
        reply.send(Message.obtain(null, SNAPSHOT).apply {
            arg1 = token
            data = Bundle().apply { putString("snapshot", snapshot) }
        })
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
        /** Built at least once in this process: from then on every request gets a fresh snapshot. */
        @Volatile var built = false
    }
}

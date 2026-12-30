package com.xingxuan.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.xingxuan.tv.data.AppLocale
import com.xingxuan.tv.ghcp.GenHomeContent
import com.xingxuan.tv.ui.DesignScale
import com.xingxuan.tv.ui.Perf
import com.xingxuan.tv.ui.Root
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Drop savedInstanceState before ComponentActivity restores SavedStateRegistry:
        // we hold no rememberSaveable UI state, and cross-version / Android 9 restores of Compose's
        // obfuscated ParcelableMapHolder throw BadParcelableException (ClassNotFoundException).
        val restoring = savedInstanceState != null
        super.onCreate(null)
        val app = application as XingXuanApp
        // Test switch: `am start -n com.xingxuan.tv/.MainActivity --ez lite true` forces the low-end path.
        if (intent.getBooleanExtra("lite", false)) Perf.lite = true
        if (!restoring) {
            takeDeepLink(intent)
            app.analytics.event("app_open", mapOf("source" to if (app.openLink.value != null) "gentv" else "launcher"))
        }
        val showSplash = !restoring && app.openLink.value == null && !intent.getBooleanExtra("skipSplash", false)
        setContent { DesignScale { Root(app, initialSplash = showSplash) } }
        // Compose paints its own full-screen background; drop the window's so each frame fills the screen once, not twice.
        window.setBackgroundDrawable(null)
        // Our own update check first: it is one API call, and a due catalog refresh (two per app) can use up
        // GitHub's 60-an-hour unauthenticated limit on its own.
        // The published catalog (CDN, no API quota) loads alongside; the GitHub refresh runs on whichever list it brings.
        lifecycleScope.launch {
            val remote = async { app.catalog.fetchRemote() }
            val statsJob = async { app.stats.fetchRemote() }
            app.self.check()
            remote.await()
            statsJob.await()
            app.catalog.refresh()
        }
    }

    // singleTask: a card picked on the GenTV home while we're already running lands here.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeDeepLink(intent)
    }

    /** GenTV card → an app's detail page or a topic's list. The extra is only a hint: unknown ids are dropped in Root. */
    private fun takeDeepLink(intent: Intent?) {
        GenHomeContent.linkFromAction(intent?.getStringExtra(GenHomeContent.ACTION_ID_EXTRA))
            ?.let { (application as XingXuanApp).openLink.value = it }
    }

    override fun onPause() {
        super.onPause()
        val app = application as XingXuanApp
        app.analytics.pause()
        app.installs.onHostPause()
    }

    override fun onResume() {
        super.onResume()
        val app = application as XingXuanApp
        app.analytics.resume()
        // The system installer / uninstaller may have changed things while we were away,
        // or a vendor confirmation screen may have closed without sending a final broadcast.
        app.installs.onHostResume()
    }
}

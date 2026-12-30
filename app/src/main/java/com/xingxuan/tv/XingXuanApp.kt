package com.xingxuan.tv

import android.app.ActivityManager
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.xingxuan.tv.data.Analytics
import com.xingxuan.tv.data.CatalogRepository
import com.xingxuan.tv.data.SelfUpdater
import com.xingxuan.tv.data.StoreEndpoints
import com.xingxuan.tv.data.StoreStatsRepository
import com.xingxuan.tv.ghcp.HomeLink
import com.xingxuan.tv.install.InstallManager
import com.xingxuan.tv.ui.Perf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class XingXuanApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        com.xingxuan.tv.data.AppLocale.init(this)
        val am = getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        // 512 MB–1 GB boxes (and anything the system flags as low-RAM) get the light rendering path.
        Perf.lite = am.isLowRamDevice || mem.totalMem < 1_400L * 1024 * 1024 || am.memoryClass <= 96
        // 友盟+ requires pre-init in Application.onCreate; it collects nothing until the user agrees.
        analytics.preInit()
        analytics.bindTransport(apiHttp, scope)
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Page to open next for a card picked on the GenTV home; Root consumes it. */
    val openLink = MutableStateFlow<HomeLink?>(null)

    private val baseHttp: OkHttpClient by lazy {
        com.xingxuan.tv.data.LegacyTls.configure(
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("User-Agent", "XingXuanTV/${BuildConfig.VERSION_NAME}").build())
                },
            this,
        ).build()
    }

    /** API calls (catalog, self-update, stats, events): tight timeouts so hung domains fail over fast. */
    val apiHttp: OkHttpClient by lazy {
        baseHttp.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .cache(Cache(File(cacheDir, "http"), 16L * 1024 * 1024))
            .build()
    }

    /** Remote image loads via Coil: automatic failover across healthy dual CDNs and API mirrors. */
    val imageHttp: OkHttpClient by lazy {
        baseHttp.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .addInterceptor(StoreEndpoints.imageFailoverInterceptor())
            .build()
    }

    /** APK downloads: no cache, 10s connect / 30s stalled-read timeout so dead mirrors fail over promptly. */
    val downloadHttp: OkHttpClient by lazy {
        baseHttp.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val catalog: CatalogRepository by lazy { CatalogRepository(this, apiHttp) }
    val self: SelfUpdater by lazy { SelfUpdater(this, apiHttp) }
    val stats: StoreStatsRepository by lazy { StoreStatsRepository(this, apiHttp) }
    val analytics: Analytics by lazy { Analytics(this) }
    val installs: InstallManager by lazy {
        InstallManager(this, downloadHttp, catalog, scope, self.entry, analytics, onDownloadDone = { stats.recordLocalDownload(it) })
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { imageHttp })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (Perf.lite) 0.14 else 0.22).build() }
            .diskCache { DiskCache.Builder().directory(File(cacheDir, "images")).maxSizeBytes(if (Perf.lite) 32L * 1024 * 1024 else 64L * 1024 * 1024).build() }
            // Skip crossfade so fast shelf scrolling never triggers 11 frames of extra alpha compositing per tile.
            .crossfade(0)
            // Opaque JPEG tiles/screenshots look identical in RGB_565 while halving texture memory & GPU upload time.
            .allowRgb565(true)
            .build()
}

package com.xingxuan.tv.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog

/** Catalog image path → loadable URI: bundled assets are relative paths, remote-catalog images are URLs. */
fun imageUri(path: String): String = if ("://" in path) path else "file:///android_asset/$path"

/**
 * The detail page's artwork band: a featured hero from the assets, else the picture the build script picked
 * (feature graphic / TV screenshot / repo screenshot, on the network), else the first TV screenshot.
 */
fun detailHero(catalog: Catalog, app: AppEntry): String? =
    (catalog.featured.firstOrNull { it.app == app.id }?.hero ?: app.hero ?: app.screenshots.firstOrNull())?.let(::imageUri)

/** The bundled blurred backdrop, shown at once under the hero (and alone when there is no hero). */
fun detailAmbient(app: AppEntry): String? = app.ambient?.let(::imageUri)

const val HERO_W = 1920
const val HERO_H = 760

/**
 * One image request with a fixed pixel size, built the same way for prefetching and for display: same data,
 * same size → the displayed image is a memory-cache hit, which Coil serves in the very first frame
 * (no empty band, no fade). Sizes are design dp, converted with the same 1920-wide scale as [DesignScale].
 */
fun sizedRequest(context: Context, data: String, wDp: Int, hDp: Int): ImageRequest {
    val dm = context.resources.displayMetrics
    val s = maxOf(dm.widthPixels, dm.heightPixels) / 1920f
    return ImageRequest.Builder(context.applicationContext)
        .data(data)
        .size((wDp * s).toInt(), (hDp * s).toInt())
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .build()
}

@Composable
fun rememberSizedRequest(data: String, wDp: Int, hDp: Int): ImageRequest {
    val context = LocalContext.current
    return remember(context.applicationContext, data, wDp, hDp) { sizedRequest(context, data, wDp, hDp) }
}

/** Warm the memory cache with an app's detail artwork, so opening the app shows it at once. */
fun prefetchDetail(context: Context, catalog: Catalog, app: AppEntry) {
    val loader = SingletonImageLoader.get(context)
    detailAmbient(app)?.let { loader.enqueue(sizedRequest(context, it, HERO_W, HERO_H)) }
    detailHero(catalog, app)?.let { loader.enqueue(sizedRequest(context, it, HERO_W, HERO_H)) }
    loader.enqueue(sizedRequest(context, app.tileUri, DETAIL_TILE_W, DETAIL_TILE_H))
}

const val DETAIL_TILE_W = 280
const val DETAIL_TILE_H = 175

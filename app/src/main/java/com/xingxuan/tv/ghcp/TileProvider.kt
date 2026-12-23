package com.xingxuan.tv.ghcp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import com.xingxuan.tv.BuildConfig
import com.xingxuan.tv.XingXuanApp
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.install.InstallState
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.max
import kotlin.math.min

/**
 * Serves Crisp Warm-Porcelain & Sky-Mist (清爽无泥灰浅主题) editorial artwork to GenTV (GHCP 1) as
 * `content://<applicationId>.ghcp/<kind>/<id>/v<versionCode>-<design>`.
 *
 * Optical cleanliness design:
 * GenTV overlays cool deep-navy readability scrims (`0x59000000` / `0xD9060910` / `0x9608111D`) on
 * text-bearing edges. Rather than painting extra dark/brown veils onto beige (which creates muddy
 * olive-gray midtones), every card pairs a clean, hue-pure sky-mist edge that resonates optically
 * with GenTV's scrim and releases briskly into spotless warm porcelain (`#FFFDF9`) with TVBee's
 * signature honey-gold accents (`#FFD644` / `#F5A600`).
 */
class TileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor =
        openAssetFile(uri, mode, null)

    override fun openAssetFile(uri: Uri, mode: String, signal: CancellationSignal?): AssetFileDescriptor {
        if (mode != "r") throw SecurityException("read-only")
        signal?.throwIfCanceled()
        val seg = uri.pathSegments
        if (seg.size != 3 || seg[0] !in KINDS || !ID.matches(seg[1])) throw FileNotFoundException(uri.toString())
        val file = cover(context!!, seg[0], seg[1], signal)
        signal?.throwIfCanceled()
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, file.length())
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = throw UnsupportedOperationException()
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = throw UnsupportedOperationException()

    companion object {
        const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.ghcp"
        val ID = Regex("[a-z0-9_-]{1,60}")
        private const val TILES = "tiles"
        private const val SPOTLIGHTS = "spotlights"
        private const val ROWS = "rows"
        private const val TOPICS = "topics"
        private const val UPDATES = "updates"
        // Clean editorial channels tailored for GHCP layout level 1 (no forced scrim workarounds).
        private const val ART = "art"
        private const val HERO_TOPIC = "htopic"
        private const val HERO_UPDATES = "hupdates"
        private val KINDS = setOf(TILES, SPOTLIGHTS, ROWS, TOPICS, UPDATES, ART, HERO_TOPIC, HERO_UPDATES)

        /** Bumped whenever the visual composition changes within the same versionCode. */
        private const val DESIGN = 12
        const val VERSION = "v${BuildConfig.VERSION_CODE}-$DESIGN"
        val prefixes: List<Uri> = KINDS.map { Uri.parse("content://$AUTHORITY/$it") }

        private const val MAX_CACHE_FILES = 128

        // Crisp TVBee Warm-Porcelain & Sky-Mist Optical Palette (legacy media_grid)
        private const val PURE_PORCELAIN = 0xFFFFFDF9.toInt()
        private const val WARM_IVORY = 0xFFF9F6EE.toInt()
        private const val SKY_TOP = 0xFF306898.toInt()      // clean luminous cerulean-teal
        private const val SKY_MIST = 0xFF6C92CE.toInt()     // clean sky-mist resonating with GenTV's 0x08111D scrim
        private const val SKY_PALE = 0xFFE8F0FC.toInt()     // airy ice-mist bridge into pure porcelain
        private const val HONEY_BRIGHT = 0xFFFFD644.toInt()
        private const val HONEY = 0xFFF5A600.toInt()
        // Obsidian-Honey Gallery Palette (GHCP layout level 1)
        private const val OBSIDIAN_TOP = 0xFF1F1914.toInt()
        private const val OBSIDIAN_DEEP = 0xFF110E0B.toInt()

        fun uri(appId: String) = build(TILES, appId)
        fun spotlightUri(appId: String) = build(SPOTLIGHTS, appId)
        fun rowUri(appId: String) = build(ROWS, appId)
        fun topicUri(collectionId: String) = build(TOPICS, collectionId)
        fun updatesUri(key: String) = build(UPDATES, key)
        fun artUri(appId: String) = build(ART, appId)
        fun heroTopicUri(collectionId: String) = build(HERO_TOPIC, collectionId)
        fun heroUpdatesUri(key: String) = build(HERO_UPDATES, key)

        private fun build(kind: String, id: String): Uri = Uri.Builder()
            .scheme("content")
            .authority(AUTHORITY)
            .appendPath(kind)
            .appendPath(id)
            .appendPath(VERSION)
            .build()

        private val lock = Any()
        @Volatile private var swept = false

        private fun cover(context: Context, kind: String, id: String, signal: CancellationSignal?): File = synchronized(lock) {
            signal?.throwIfCanceled()
            val dir = File(context.cacheDir, "ghcp").apply { mkdirs() }
            val suffix = "-$VERSION.jpg"
            if (!swept) {
                dir.listFiles()?.filterNot { it.name.endsWith(suffix) }?.forEach { it.delete() }
                swept = true
            }
            val file = File(dir, "$kind-$id$suffix")
            if (file.length() > 0) return file
            val bitmap = when (kind) {
                TOPICS -> renderTopic(context, id, signal)
                UPDATES -> renderUpdates(context, signal)
                SPOTLIGHTS -> renderSpotlight(context, id, signal)
                ROWS -> renderRow(context, id, signal)
                ART -> renderCleanArt(context, id, signal)
                HERO_TOPIC -> renderHeroTopic(context, id, signal)
                HERO_UPDATES -> renderHeroUpdates(context)
                else -> renderLegacyTile(context, id, signal)
            }
            signal?.throwIfCanceled()
            val tmp = File(dir, "$kind-$id.tmp")
            try {
                tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 91, it) }
            } finally {
                bitmap.recycle()
            }
            if (!tmp.renameTo(file)) throw FileNotFoundException(id)
            pruneCache(dir)
            file
        }

        private fun pruneCache(dir: File) {
            val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".jpg") } ?: return
            if (files.size <= MAX_CACHE_FILES) return
            files.sortedBy { it.lastModified() }.take(files.size - MAX_CACHE_FILES).forEach { it.delete() }
        }

        // ------------------------------------------------------------------ Lead: Topic (480 × 600)

        private fun renderTopic(context: Context, id: String, signal: CancellationSignal?): Bitmap {
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val c = catalog.collections.firstOrNull { it.id == id } ?: throw FileNotFoundException(id)
            val w = 480
            val h = 600
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val parsed = c.colors.mapNotNull { parseColorOrNull(it) }
            val accentA = parsed.firstOrNull() ?: SKY_TOP
            // Clean sky-tinted topic header (never muddy brown/gray) -> ice mist -> pure sunlit porcelain
            val headerColor = blend(SKY_TOP, accentA, 0.30f)
            val midColor = blend(SKY_PALE, accentA, 0.08f)

            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(headerColor, midColor, PURE_PORCELAIN, WARM_IVORY),
                    floatArrayOf(0f, 0.36f, 0.56f, 1f),
                    Shader.TileMode.CLAMP,
                )
            })

            // Crisp sunlit highlights (zero muddy overlay)
            drawRadialGlow(canvas, w * 0.90f, h * 0.08f, w * 0.55f, 0xFF8CD2FF.toInt(), 46)
            drawRadialGlow(canvas, w * 0.84f, h * 0.92f, w * 0.65f, HONEY_BRIGHT, 58)

            // Up to 4 representative app tiles floating cleanly over pure porcelain
            val tiles = c.apps.mapNotNull { catalog.app(it) }
                .take(4)
                .mapNotNull { a -> signal?.throwIfCanceled(); appTile16x10(context, a) }
            if (tiles.isNotEmpty()) {
                fun tileAt(i: Int) = tiles[i % tiles.size]
                if (tiles.size >= 2) {
                    drawFloatingCard(canvas, tileAt(1), 122f, 352f, 196f, 122f, 16f, 7.0f, 235, 210)
                }
                if (tiles.size >= 3) {
                    drawFloatingCard(canvas, tileAt(2), 368f, 374f, 206f, 129f, 16f, -6.0f, 244, 215)
                }
                if (tiles.size >= 4) {
                    drawFloatingCard(canvas, tileAt(3), 126f, 510f, 178f, 111f, 14f, -4.0f, 235, 195)
                }
                drawFloatingCard(canvas, tileAt(0), 276f, 458f, 260f, 162f, 20f, -2.4f, 255, 240)
                tiles.forEach { it.recycle() }
            }

            drawFourPointStar(canvas, w - 40f, 42f, 13f, 3.6f, Color.argb(240, 255, 232, 128))
            drawTopSpecular(canvas, w, 90)
            return out
        }

        // ------------------------------------------------------------------ Lead: Updates (480 × 600)

        private fun renderUpdates(context: Context, signal: CancellationSignal?): Bitmap {
            val app = context.applicationContext as XingXuanApp
            val catalog = app.catalog.catalog.value
            val states = app.installs.states.value
            val updatable = catalog.apps.filter { (states[it.id] as? InstallState.Installed)?.update == true }.take(3)

            val w = 480
            val h = 600
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            // Crisp sapphire-blue top -> airy mist -> sunlit honey-porcelain floor
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(0xFF36629E.toInt(), SKY_PALE, PURE_PORCELAIN, 0xFFFFF6DB.toInt()),
                    floatArrayOf(0f, 0.36f, 0.56f, 1f),
                    Shader.TileMode.CLAMP,
                )
            })
            drawRadialGlow(canvas, w * 0.78f, h * 0.86f, w * 0.78f, HONEY_BRIGHT, 96)
            drawRadialGlow(canvas, w * 0.22f, h * 0.90f, w * 0.56f, HONEY, 42)

            val tiles = updatable.mapNotNull { a -> signal?.throwIfCanceled(); appTile16x10(context, a) }
            if (tiles.isNotEmpty()) {
                if (tiles.size >= 3) {
                    drawFloatingCard(canvas, tiles[2], 130f, 372f, 198f, 124f, 16f, 7.5f, 235, 210)
                }
                if (tiles.size >= 2) {
                    drawFloatingCard(canvas, tiles[1], 354f, 386f, 212f, 132f, 16f, -6.5f, 245, 215)
                }
                drawFloatingCard(canvas, tiles[0], 246f, 466f, 272f, 170f, 20f, -2.4f, 255, 240)
                tiles.forEach { it.recycle() }
            }

            drawFourPointStar(canvas, w - 40f, 44f, 15f, 4.0f, Color.argb(248, 255, 232, 124))
            drawFourPointStar(canvas, w - 70f, 70f, 7.5f, 2.2f, Color.argb(200, 255, 222, 108))
            drawTopSpecular(canvas, w, 96)
            return out
        }

        // ------------------------------------------------------------------ Stacked Card: Spotlight (480 × 300)

        private fun renderSpotlight(context: Context, id: String, signal: CancellationSignal?): Bitmap {
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val entry = catalog.app(id) ?: throw FileNotFoundException(id)
            signal?.throwIfCanceled()
            val tile = appTile16x10(context, entry)
            val w = 480
            val h = 300
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val accent = parseColorOrNull(entry.color) ?: HONEY

            // Spotless pearl-porcelain canvas with crisp upper-right brand glow (zero murky bottom brown!)
            drawLinearBg(canvas, w, h, PURE_PORCELAIN, 0xFFF3F6FC.toInt())
            drawRadialGlow(canvas, w * 0.76f, h * 0.28f, w * 0.62f, accent, 58)

            // Crisp bright white paper backplate
            val ghost = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(225, 255, 255, 255)
                setShadowLayer(12f, 0f, 6f, Color.argb(32, 18, 32, 56))
            }
            canvas.save()
            canvas.rotate(5.2f, 310f, 106f)
            canvas.drawRoundRect(RectF(216f, 48f, 404f, 164f), 17f, 17f, ghost)
            canvas.restore()

            // Floating 16:10 app card positioned upper-right
            drawFloatingCard(canvas, tile, 324f, 102f, 224f, 140f, 17f, -4.0f, 255, 235)
            tile.recycle()

            // Cool clear sky-mist whisper at bottom edge resonating cleanly with GenTV's 0xD9060910 scrim
            canvas.drawRect(0f, h * 0.62f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, h * 0.62f, 0f, h.toFloat(),
                    Color.TRANSPARENT, Color.argb(104, 120, 148, 192),
                    Shader.TileMode.CLAMP,
                )
            })

            drawTopSpecular(canvas, w, 140)
            return out
        }

        // ------------------------------------------------------------------ List Row Background (480 × 180)

        private fun renderRow(context: Context, id: String, signal: CancellationSignal?): Bitmap {
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val entry = catalog.app(id) ?: throw FileNotFoundException(id)
            signal?.throwIfCanceled()
            val tile = appTile16x10(context, entry)
            val w = 480
            val h = 180
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val accent = parseColorOrNull(entry.color) ?: HONEY

            // Crisp Sky-Mist -> Ice-Pale -> Spotless Warm Porcelain (matches default grid, zero gray mud!)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), 0f,
                    intArrayOf(SKY_MIST, SKY_PALE, PURE_PORCELAIN),
                    floatArrayOf(0f, 0.46f, 1f),
                    Shader.TileMode.CLAMP,
                )
            })

            // Subtle crisp brand halo strictly behind right-side micro-tile
            drawRadialGlow(canvas, w * 0.84f, h * 0.50f, w * 0.28f, accent, 34)

            // Right-third floating 16:10 app micro-tile
            drawFloatingCard(canvas, tile, 390f, 90f, 136f, 85f, 12f, -2.0f, 255, 225)
            tile.recycle()

            drawTopSpecular(canvas, w, 110)
            return out
        }

        // ------------------------------------------------------------------ Legacy media_row Card (380 × 300)

        private fun renderLegacyTile(context: Context, id: String, signal: CancellationSignal?): Bitmap {
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val entry = catalog.app(id) ?: throw FileNotFoundException(id)
            signal?.throwIfCanceled()
            val tile = appTile16x10(context, entry)
            val w = 380
            val h = 300
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val accent = parseColorOrNull(entry.color) ?: HONEY
            drawLinearBg(canvas, w, h, PURE_PORCELAIN, WARM_IVORY)
            drawRadialGlow(canvas, w * 0.72f, h * 0.28f, w * 0.64f, accent, 48)
            drawRadialGlow(canvas, w * 0.20f, h * 0.20f, w * 0.58f, HONEY_BRIGHT, 46)

            val tw = w * 0.82f
            val th = tw * 10f / 16f
            drawFloatingCard(canvas, tile, w * 0.5f, h * 0.49f, tw, th, 16f, -1.5f, 255, 230)
            tile.recycle()

            drawTopSpecular(canvas, w, 130)
            return out
        }

        // ------------------------------------------------------------------ GHCP layout: Clean Art (480 × 300)

        /**
         * Pure 16:10 app poster for GHCP layout level 1.
         * Rich dark banners bleed edge-to-edge; light/white-backdrop tiles (or icon-only apps) are
         * automatically framed inside an obsidian studio showcase stage so no harsh bright block
         * clashes with the dark glass bento gallery.
         */
        private fun renderCleanArt(context: Context, id: String, signal: CancellationSignal?): Bitmap {
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val entry = catalog.app(id) ?: throw FileNotFoundException(id)
            signal?.throwIfCanceled()
            val w = 480
            val h = 300
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val c = parseColorOrNull(entry.color) ?: HONEY
            val d = parseColorOrNull(entry.colorDark) ?: OBSIDIAN_DEEP
            val raw = rawAppImage(context, entry) { it.tile }
            val brightOrIcon = raw != null && (entry.isRemoteIconTile || isBrightBackdrop(raw))
            if (raw != null && !brightOrIcon) {
                drawCenterCrop(canvas, raw, w, h)
                raw.recycle()
                drawTopSpecular(canvas, w, 42)
            } else {
                // Sculpted obsidian-tinted studio backdrop so light icons harmonize seamlessly
                val bgTop = blend(OBSIDIAN_TOP, c, 0.28f)
                val bgBot = blend(OBSIDIAN_DEEP, d, 0.36f)
                drawLinearBg(canvas, w, h, bgTop, bgBot)
                drawRadialGlow(canvas, w * 0.50f, h * 0.42f, w * 0.58f, c, 74)
                drawRadialGlow(canvas, w * 0.86f, h * 0.14f, w * 0.42f, HONEY_BRIGHT, 34)
                if (raw != null) {
                    val aspect = raw.width.toFloat() / max(1, raw.height).toFloat()
                    val cardH = if (entry.isRemoteIconTile) h * 0.54f else h * 0.62f
                    val cardW = (cardH * aspect.coerceIn(1.0f, 1.6f)).coerceAtMost(w * 0.68f)
                    val left = (w - cardW) / 2f
                    val top = (h - cardH) / 2f - h * 0.06f
                    val radius = if (entry.isRemoteIconTile) cardH * 0.24f else 20f
                    drawRoundedImage(canvas, raw, RectF(left, top, left + cardW, top + cardH), radius, 255, 200)
                    raw.recycle()
                }
                drawTopSpecular(canvas, w, 48)
            }
            return out
        }

        /** Samples perimeter pixels to detect white or light-gray card backdrops that clash on dark glass. */
        private fun isBrightBackdrop(bmp: Bitmap): Boolean {
            val bw = bmp.width
            val bh = bmp.height
            if (bw < 8 || bh < 8) return false
            val xs = intArrayOf(2, bw / 4, bw / 2, bw * 3 / 4, bw - 3)
            val ys = intArrayOf(2, bh / 4, bh / 2, bh * 3 / 4, bh - 3)
            var sum = 0.0
            var count = 0
            for (x in xs) {
                for (y in intArrayOf(2, bh - 3)) {
                    val px = bmp.getPixel(x.coerceIn(0, bw - 1), y.coerceIn(0, bh - 1))
                    sum += 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                    count++
                }
            }
            for (y in ys) {
                for (x in intArrayOf(2, bw - 3)) {
                    val px = bmp.getPixel(x.coerceIn(0, bw - 1), y.coerceIn(0, bh - 1))
                    sum += 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                    count++
                }
            }
            return count > 0 && (sum / count) > 135.0
        }

        // ------------------------------------------------------------------ GHCP layout: Obsidian Hero Topic (480 × 600)

        /** Maps any built-in or remote collection ID to its curated 2x-supersampled studio optical artwork. */
        private fun heroAssetForTopic(id: String): String = when (id) {
            "gameroom", "cloudgame" -> "ghcp/hero_gameroom.jpg"
            "hometheater", "musthave", "aggregator" -> "ghcp/hero_hometheater.jpg"
            "noads" -> "ghcp/hero_noads.jpg"
            "music", "music_ktv" -> "ghcp/hero_music.jpg"
            "toolbox", "nascloud" -> "ghcp/hero_toolbox.jpg"
            "launchers" -> "ghcp/hero_launchers.jpg"
            "shortdrama", "kidsbest", "parents" -> "ghcp/hero_shortdrama.jpg"
            else -> "ghcp/hero_hometheater.jpg"
        }

        /** Gallery-grade optical glass studio poster for the lead topic card. */
        private fun renderHeroTopic(context: Context, id: String, signal: CancellationSignal?): Bitmap {
            signal?.throwIfCanceled()
            asset(context, heroAssetForTopic(id))?.let { return it }

            // Procedural obsidian fallback only if packaged asset is absent
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val c = catalog.collections.firstOrNull { it.id == id } ?: throw FileNotFoundException(id)
            val w = 480
            val h = 600
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val accentA = c.colors.firstNotNullOfOrNull { parseColorOrNull(it) } ?: HONEY
            drawLinearBg(canvas, w, h, blend(OBSIDIAN_TOP, accentA, 0.34f), OBSIDIAN_DEEP)
            drawRadialGlow(canvas, w * 0.50f, h * 0.38f, w * 0.68f, accentA, 92)
            drawRadialGlow(canvas, w * 0.78f, h * 0.24f, w * 0.48f, HONEY_BRIGHT, 46)
            drawFourPointStar(canvas, w - 42f, 44f, 12f, 3.2f, Color.argb(235, 255, 216, 88))
            drawTopSpecular(canvas, w, 72)
            return out
        }

        // ------------------------------------------------------------------ GHCP layout: Obsidian Updates Aura (480 × 600)

        /** Gallery-grade optical star crystal backdrop for the updates beacon card. */
        private fun renderHeroUpdates(context: Context): Bitmap {
            asset(context, "ghcp/hero_updates.jpg")?.let { return it }
            val w = 480
            val h = 600
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            drawLinearBg(canvas, w, h, 0xFF281E11.toInt(), OBSIDIAN_DEEP)
            drawRadialGlow(canvas, w * 0.80f, h * 0.20f, w * 0.72f, HONEY_BRIGHT, 86)
            drawFourPointStar(canvas, w - 52f, 56f, 16f, 4.0f, Color.argb(235, 255, 216, 88))
            drawTopSpecular(canvas, w, 78)
            return out
        }

        // ------------------------------------------------------------------ App 16:10 Tile Synthesis

        private fun appTile16x10(context: Context, app: AppEntry): Bitmap {
            val w = 320
            val h = 200
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val c = parseColorOrNull(app.color) ?: 0xFF4F5D75.toInt()
            val d = parseColorOrNull(app.colorDark) ?: 0xFF1C2333.toInt()
            drawLinearBg(canvas, w, h, c, d)

            val raw = rawAppImage(context, app) { it.tile }
            if (raw != null) {
                if (app.isRemoteIconTile) {
                    drawRadialGlow(canvas, w * 0.28f, h * 0.22f, w * 0.65f, Color.WHITE, 34)
                    val iconSize = h * 0.62f
                    val left = (w - iconSize) / 2f
                    val top = (h - iconSize) / 2f
                    drawRoundedImage(canvas, raw, RectF(left, top, left + iconSize, top + iconSize), iconSize * 0.22f, 255, 160)
                } else {
                    drawCenterCrop(canvas, raw, w, h)
                }
                raw.recycle()
            } else {
                drawRadialGlow(canvas, w * 0.72f, h * 0.30f, w * 0.70f, Color.WHITE, 38)
            }
            return out
        }

        private fun asset(context: Context, path: String): Bitmap? =
            runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

        private fun rawAppImage(context: Context, app: AppEntry, pick: (AppEntry) -> String?): Bitmap? {
            val path = pick(app) ?: return null
            if (path.isEmpty()) return null
            if ("://" !in path) return asset(context, path)
            val hostApp = context.applicationContext as XingXuanApp
            return runCatching {
                hostApp.apiHttp.newCall(Request.Builder().url(path).build()).execute().use { r ->
                    if (r.isSuccessful) BitmapFactory.decodeStream(r.body.byteStream()) else null
                }
            }.getOrNull()
        }

        // ------------------------------------------------------------------ Drawing Primitives

        private fun drawLinearBg(canvas: Canvas, w: Int, h: Int, topLeft: Int, bottomRight: Int) {
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), topLeft, bottomRight, Shader.TileMode.CLAMP)
            })
        }

        private fun drawRadialGlow(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, maxAlpha: Int) {
            val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
            canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), Paint().apply {
                shader = RadialGradient(
                    cx, cy, max(1f, radius),
                    intArrayOf(Color.argb(maxAlpha, r, g, b), Color.argb(maxAlpha / 3, r, g, b), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP,
                )
            })
        }

        private fun drawTopSpecular(canvas: Canvas, w: Int, alpha: Int) {
            val p = Paint()
            p.color = Color.argb(alpha, 255, 255, 255)
            canvas.drawRect(0f, 0f, w.toFloat(), 1.5f, p)
        }

        private fun drawFourPointStar(canvas: Canvas, cx: Float, cy: Float, rOuter: Float, rInner: Float, color: Int) {
            val k = rInner * 0.72f
            val path = Path().apply {
                moveTo(cx, cy - rOuter)
                quadTo(cx + k, cy - k, cx + rOuter, cy)
                quadTo(cx + k, cy + k, cx, cy + rOuter)
                quadTo(cx - k, cy + k, cx - rOuter, cy)
                quadTo(cx - k, cy - k, cx, cy - rOuter)
                close()
            }
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                setShadowLayer(rOuter * 0.45f, 0f, 0f, Color.argb(90, Color.red(color), Color.green(color), Color.blue(color)))
            })
        }

        private fun drawCenterCrop(canvas: Canvas, image: Bitmap, w: Int, h: Int) {
            val s = max(w / image.width.toFloat(), h / image.height.toFloat())
            val dw = image.width * s
            val dh = image.height * s
            canvas.drawBitmap(
                image, null,
                RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
        }

        private fun drawFloatingCard(
            canvas: Canvas,
            image: Bitmap,
            cx: Float,
            cy: Float,
            w: Float,
            h: Float,
            radius: Float,
            angleDeg: Float,
            alpha: Int,
            rimAlpha: Int,
        ) {
            val rect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            canvas.save()
            if (angleDeg != 0f) canvas.rotate(angleDeg, cx, cy)
            drawRoundedImage(canvas, image, rect, radius, alpha, rimAlpha)
            canvas.restore()
        }

        private fun drawRoundedImage(
            canvas: Canvas,
            image: Bitmap,
            rect: RectF,
            radius: Float,
            alpha: Int,
            rimAlpha: Int,
        ) {
            // Crisp cool-slate studio drop shadow (keeps porcelain spotless, never muddy brown)
            val shadowScale = alpha / 255f
            val ambientShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((28 * shadowScale).toInt(), 18, 32, 56)
                setShadowLayer(radius * 1.2f, 0f, radius * 0.50f, Color.argb((68 * shadowScale).toInt(), 18, 32, 56))
            }
            canvas.drawRoundRect(rect, radius, radius, ambientShadow)

            val scale = max(rect.width() / image.width, rect.height() / image.height)
            val dx = rect.left + (rect.width() - image.width * scale) / 2f
            val dy = rect.top + (rect.height() - image.height * scale) / 2f
            val bmpShader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(dx, dy)
                })
            }
            val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.shader = bmpShader
                this.alpha = alpha
            }
            canvas.drawRoundRect(rect, radius, radius, fill)

            if (rimAlpha > 0) {
                val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.5f
                    this.shader = LinearGradient(
                        rect.left, rect.top, rect.left, rect.bottom,
                        Color.argb((rimAlpha * shadowScale).toInt(), 255, 255, 255),
                        Color.argb((rimAlpha * 0.40f * shadowScale).toInt(), 255, 255, 255),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(RectF(rect.left + 0.75f, rect.top + 0.75f, rect.right - 0.75f, rect.bottom - 0.75f), radius, radius, rim)
            }
        }

        private fun parseColorOrNull(hex: String): Int? =
            runCatching { Color.parseColor(hex) }.getOrNull()

        private fun blend(a: Int, b: Int, t: Float): Int {
            val k = min(1f, max(0f, t))
            return Color.rgb(
                (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
                (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
                (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt(),
            )
        }
    }
}

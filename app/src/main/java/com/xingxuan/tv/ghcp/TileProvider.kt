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
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.xingxuan.tv.BuildConfig
import com.xingxuan.tv.XingXuanApp
import com.xingxuan.tv.data.AppEntry
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.max

/**
 * Serves card covers to GenTV as `content://com.xingxuan.tv.ghcp/<kind>/<id>/v<versionCode>-<design>`.
 *
 * GHCP 1 only reads images from the extension's own provider. This one is not exported: the content service grants
 * GenTV read access to the cover directories, and nothing else is readable. The version segment changes with every
 * build, so a re-drawn cover never hides behind the host's per-URI de-duplication.
 *
 * Covers are made for the host's cards rather than handed over raw, and carry no text (GenTV draws the titles):
 * - `tiles`: media-row card, 380 × 300 — the app's 16:10 tile as a rounded card on its blurred colour field. GenTV
 *   decodes card images within 480 × 300 and centre-crops them to about 1.27 : 1, so the tile arrives whole and sharp.
 * - `icons`: media-grid middle card and list thumbnail — the app's 16:10 tile itself.
 * - `topics`: media-grid lead card, 480 × 600 (decoded within 600 × 600, shown at about 4 : 5) — an editorial cover:
 *   the collection's gradient with a tilted wall of its apps' tiles below; GenTV writes the topic's name at the top left.
 * Rendered once per build into the cache directory.
 */
class TileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        if (mode != "r") throw SecurityException("read-only")
        val seg = uri.pathSegments
        if (seg.size != 3 || seg[0] !in KINDS || !ID.matches(seg[1])) throw FileNotFoundException(uri.toString())
        val file = cover(context!!, seg[0], seg[1])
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
        private const val ICONS = "icons"
        private const val TOPICS = "topics"
        private val KINDS = setOf(TILES, ICONS, TOPICS)
        /** Bumped when the cover artwork changes within one build number, so neither cache serves the old drawing. */
        private const val DESIGN = 5
        /** Cover URI version: build number and artwork design. */
        const val VERSION = "v${BuildConfig.VERSION_CODE}-$DESIGN"
        val prefixes: List<Uri> = KINDS.map { Uri.parse("content://$AUTHORITY/$it") }

        fun uri(appId: String) = build(TILES, appId)
        fun iconUri(appId: String) = build(ICONS, appId)
        fun topicUri(collectionId: String) = build(TOPICS, collectionId)
        private fun build(kind: String, id: String): Uri = Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(kind).appendPath(id).appendPath(VERSION).build()

        private val lock = Any()
        @Volatile private var swept = false

        private fun cover(context: Context, kind: String, id: String): File = synchronized(lock) {
            val dir = File(context.cacheDir, "ghcp").apply { mkdirs() }
            val suffix = "-$VERSION.jpg"
            if (!swept) { dir.listFiles()?.filterNot { it.name.endsWith(suffix) }?.forEach { it.delete() }; swept = true }
            val file = File(dir, "$kind-$id$suffix")
            if (file.length() > 0) return file
            val bitmap = when (kind) {
                TOPICS -> topic(context, id)
                ICONS -> appImage(context, id) { it.tile } ?: throw FileNotFoundException(id)
                else -> onField(context, id, 380, 300, tileWidth = 0.86f)
            }
            val tmp = File(dir, "$kind-$id.tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            if (!tmp.renameTo(file)) throw FileNotFoundException(id)
            file
        }

        private fun asset(context: Context, path: String): Bitmap? =
            runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

        /**
         * One of an app's catalog images ([pick]: tile / ambient): a bundled asset, or for apps added through the
         * remote catalog a CDN URL, fetched through the app's HTTP cache (we're on a binder thread, not the main one).
         */
        private fun appImage(context: Context, id: String, pick: (AppEntry) -> String?): Bitmap? {
            val app = context.applicationContext as XingXuanApp
            val path = app.catalog.catalog.value.app(id)?.let(pick) ?: return null
            if ("://" !in path) return asset(context, path)
            return runCatching {
                app.apiHttp.newCall(Request.Builder().url(path).build()).execute().use { r ->
                    if (r.isSuccessful) BitmapFactory.decodeStream(r.body.byteStream()) else null
                }
            }.getOrNull()
        }

        /** The app's tile as a rounded card ([tileWidth] of the width, a touch above the middle) on its blurred colour field. */
        private fun onField(context: Context, id: String, w: Int, h: Int, tileWidth: Float): Bitmap {
            val tile = appImage(context, id) { it.tile } ?: throw FileNotFoundException(id)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val ambient = appImage(context, id) { it.ambient }
            if (ambient != null) {
                drawCover(canvas, ambient, w, h)
                ambient.recycle()
            } else canvas.drawColor(tile.getPixel(0, 0))
            canvas.drawColor(Color.argb(46, 0, 0, 0))
            val tw = w * tileWidth
            val th = tw * tile.height / tile.width
            val left = (w - tw) / 2
            // The host's caption sits right below the cover, so optical centre is slightly high.
            val y = (h - th) / 2 - 4f
            drawCard(canvas, tile, RectF(left, y, left + tw, y + th), radius = 14f * w / 380f)
            tile.recycle()
            return out
        }

        /**
         * A collection as an editorial cover: its two-colour gradient, a tilted wall of its apps' tiles filling the
         * lower part and running off the edges, a fade back to the topic colour across the top (where GenTV writes
         * the title), and a faint print grain.
         */
        private fun topic(context: Context, id: String): Bitmap {
            val catalog = (context.applicationContext as XingXuanApp).catalog.catalog.value
            val c = catalog.collections.firstOrNull { it.id == id } ?: throw FileNotFoundException(id)
            val w = 480; val h = 600
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val colors = c.colors.mapNotNull { runCatching { Color.parseColor(it) }.getOrNull() }
                .ifEmpty { listOf(0xFF5A6478.toInt()) }
            val from = colors.first(); val to = colors.getOrElse(1) { from }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), from, to, Shader.TileMode.CLAMP)
            })

            // The wall: three tiles across, turned -14°, the rows shifted so no app sits above itself.
            val tiles = c.apps.mapNotNull { catalog.app(it) }.mapNotNull { a -> appImage(context, a.id) { it.tile } }
            if (tiles.isNotEmpty()) {
                val tw = 200f; val th = tw * 10 / 16; val gap = 18f
                canvas.save()
                canvas.rotate(-14f, w * 0.62f, h * 0.7f)
                for (r in 0 until 6) for (col in -1 until 3) {
                    val x = 40f + col * (tw + gap) + (if (r % 2 == 1) (tw + gap) / 2 else 0f)
                    val y = h * 0.30f + r * (th + gap)
                    val tile = tiles[Math.floorMod(r * 2 + col, tiles.size)]
                    drawCard(canvas, tile, RectF(x, y, x + tw, y + th), radius = 14f)
                }
                canvas.restore()
                tiles.forEach { it.recycle() }
            }

            // Back to the topic colour across the top, so the title reads on a calm field and the wall rises out of it.
            val top = blend(from, to, 0.25f)
            canvas.drawRect(0f, 0f, w.toFloat(), h * 0.62f, Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h * 0.62f,
                    intArrayOf(top, Color.argb(225, Color.red(top), Color.green(top), Color.blue(top)), top and 0x00FFFFFF),
                    floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
            })
            // A soft light at the upper right and a darker foot give the card some depth.
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = RadialGradient(w * 0.9f, 0f, w * 0.9f, Color.argb(46, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            })
            canvas.drawRect(0f, h * 0.7f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(0f, h * 0.7f, 0f, h.toFloat(), Color.TRANSPARENT, Color.argb(70, 0, 0, 0), Shader.TileMode.CLAMP)
            })
            // Print grain: barely there, but it keeps the flat colour from looking like a placeholder.
            val rnd = java.util.Random(id.hashCode().toLong())
            val dot = Paint()
            repeat(5000) {
                dot.color = if (rnd.nextBoolean()) Color.argb(12, 255, 255, 255) else Color.argb(12, 0, 0, 0)
                val x = rnd.nextInt(w).toFloat(); val y = rnd.nextInt(h).toFloat()
                canvas.drawRect(x, y, x + 1.5f, y + 1.5f, dot)
            }
            return out
        }

        private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )

        private fun drawCover(canvas: Canvas, image: Bitmap, w: Int, h: Int) {
            val s = max(w / image.width.toFloat(), h / image.height.toFloat())
            val dw = image.width * s; val dh = image.height * s
            canvas.drawBitmap(image, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }

        /** [image] filling [rect] as a rounded card with a soft shadow. */
        private fun drawCard(canvas: Canvas, image: Bitmap, rect: RectF, radius: Float) {
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(70, 0, 0, 0)
                setShadowLayer(radius, 0f, radius * 0.45f, Color.argb(110, 0, 0, 0))
            }
            canvas.drawRoundRect(rect, radius, radius, shadow)
            val shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(rect.width() / image.width, rect.height() / image.height); postTranslate(rect.left, rect.top)
                })
            }
            canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        }
    }
}

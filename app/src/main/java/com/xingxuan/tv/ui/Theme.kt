package com.xingxuan.tv.ui

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.xingxuan.tv.R

/**
 * TVBee市场 Warm-Porcelain & Honey-Gold tvOS Palette (Scheme 1):
 * 85% warm alabaster-ivory gallery canvas + 12% espresso-obsidian typography + 3% honey-gold & starlight-indigo accents,
 * directly unified with the TVBee little-bee desktop banner identity.
 */
object Palette {
    val bgTop = Color(0xFFEDE8DC)       // warm alabaster sand top
    val bg = Color(0xFFF7F5EF)          // warm porcelain ivory canvas
    val text = Color(0xFF1A130B)        // espresso obsidian (matches TVBee logo & bee body)
    /** Text on a white focused surface (pill buttons). */
    val onFocus = Color(0xFF1A130B)
    val secondary = Color(0x9E4A3F32)   // warm espresso slate 62%
    val tertiary = Color(0x705C5042)    // warm muted taupe 44%
    /** Long-form text (detail page descriptions, release notes). */
    val body = Color(0xCC3B3126)
    val separator = Color(0x181A130B)
    val hairline = Color(0x121A130B)
    val card = Color(0xC2FFFDF8)        // warm frosted cream-white 76%
    val cardSolid = Color(0xFFFFFDFA)   // opaque warm porcelain card
    val cardFocused = Color.White
    val bar = Color(0xE8E5DFD2)         // warm frosted linen floating tab bar
    val tabIdle = Color(0xB82D2419)
    val dot = Color(0x2E1A130B)         // carousel inactive dots
    val placeholder = Color(0xFFEDE8DF) // warm image placeholders
    val surface = Color(0xFFFFFDF9)     // warm toast & dialog surface
    val focus = Color.White

    // Brand signature accents extracted directly from the TVBee banner logo
    val honey = Color(0xFFF5A600)       // crisp honey-amber gold for light canvas legibility
    val honeyBright = Color(0xFFFFD43B) // luminous honey yellow on espresso-black surfaces
    val honeySoft = Color(0x1FF5A600)   // subtle 12% honey wash
    val espresso = Color(0xFF1A130B)    // deep bee-body obsidian for high-contrast brand pills
    val indigo = Color(0xFF4F46E5)      // starlight indigo from the bee's market badge (GitHub / open-source)
    val systemBlue = honey              // unified primary status accent (update dots, active markers)

    val pageBrush = Brush.verticalGradient(0f to bgTop, 0.34f to bg, 1f to bg)
}

/**
 * Low-end mode for boxes with little RAM (Android Go / 512 MB–1 GB): no resting shadows, no image
 * cross-fades, 16-bit bitmaps and a smaller image cache. Decided once at start-up in [com.xingxuan.tv.XingXuanApp].
 */
object Perf {
    @Volatile var lite: Boolean = false
}

/** tvOS-like focus motion: quick start, crisp settle (220ms keeps rapid D-pad browsing snappy). */
val TvEase = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)
const val FOCUS_MS = 220

private fun geist(w: Int) = Font(R.font.geist, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

// Variable font variationSettings requires Android 8.0 (API 26+); fall back to system default on API 23–25.
val Geist: FontFamily = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    FontFamily(geist(400), geist(500), geist(600), geist(700))
} else {
    FontFamily.Default
}

fun ts(size: Int, weight: Int = 400, color: Color = Palette.text, lineHeight: TextUnit = TextUnit.Unspecified, tracking: Float = 0f) =
    TextStyle(
        fontFamily = Geist, fontWeight = FontWeight(weight), fontSize = size.sp, color = color,
        lineHeight = lineHeight, letterSpacing = (tracking * size).sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

/**
 * Lay the whole app out on the 1920×1080 design grid: 1.dp == 1 design pixel on any TV,
 * whatever density the box reports (the Dangbei box says 240dpi, most TVs 320dpi).
 */
@Composable
fun DesignScale(content: @Composable () -> Unit) {
    val dm = LocalContext.current.resources.displayMetrics
    val scale = maxOf(dm.widthPixels, dm.heightPixels) / 1920f
    CompositionLocalProvider(LocalDensity provides Density(scale, 1f), content = content)
}

fun parseColor(hex: String, fallback: Color = Color(0xFF5A6478)): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

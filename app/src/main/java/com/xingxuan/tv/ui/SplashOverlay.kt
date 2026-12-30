package com.xingxuan.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Cold-start splash screen for TVBee 市场 (Proposal 15 · Neo Mascot · 「星芒启幕」).
 * Zero third-party animation dependencies: pure Compose Canvas + Animatable on the 1920×1080 DesignScale grid,
 * seamlessly matching Palette.pageBrush so fade-out into the home screen has zero background flash.
 */
@Composable
fun SplashOverlay(onFinished: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val timelineMs = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }
    var dismissing by remember { mutableStateOf(false) }

    fun dismiss() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            timelineMs.stop()
            val dur = if (Perf.lite) 180 else 280
            coroutineScope {
                launch { exitAlpha.animateTo(0f, tween(dur, easing = TvEase)) }
                if (!Perf.lite) launch { exitScale.animateTo(1.025f, tween(dur, easing = TvEase)) }
            }
            onFinished()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        // Wait two frames so the first frame is laid out cleanly before starting the 2.3s clock.
        withFrameNanos { }
        withFrameNanos { }
        delay(100)
        if (!dismissing) {
            timelineMs.animateTo(2300f, tween(2300, easing = LinearEasing))
            dismiss()
        }
    }

    val ms = timelineMs.value
    val brandP = easeOutCubic(norm(ms, 780f, 1280f))
    val sloganP = easeOutCubic(norm(ms, 1000f, 1500f))

    val wordmark = remember {
        buildAnnotatedString {
            append("TV")
            withStyle(SpanStyle(color = Color(0xFFD98A00))) { append("Bee") }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .zIndex(100f)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && ms >= 480f) {
                    dismiss()
                }
                true // absorb all keys while splash is visible
            }
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .then(if (Perf.lite) Modifier.background(Palette.bg) else Modifier.background(Palette.pageBrush)),
        contentAlignment = Alignment.Center,
    ) {
        // Soft ambient honey + starlight indigo glow (skipped on low-RAM boxes to avoid full-screen shader cost)
        if (!Perf.lite) {
            val glowAlpha = easeOutCubic(norm(ms, 40f, 1050f))
            Canvas(Modifier.fillMaxSize()) {
                if (glowAlpha > 0.001f) {
                    drawRect(
                        Brush.radialGradient(
                            0f to Color(0xFFFFB800).copy(alpha = 0.16f * glowAlpha),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.44f, size.height * 0.48f),
                            radius = size.width * 0.34f,
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            0f to Color(0xFF6366F1).copy(alpha = 0.12f * glowAlpha),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.59f, size.height * 0.55f),
                            radius = size.width * 0.36f,
                        )
                    )
                }
            }
        }

        // Center horizontal lockup: animated geometric bee icon left + two-line brand & slogan right
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(38.dp),
        ) {
            MarketSplashIcon(ms = ms, modifier = Modifier.size(148.dp))

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.graphicsLayer {
                        alpha = brandP
                        translationX = (-24).dp.toPx() * (1f - brandP)
                    },
                ) {
                    BasicText(wordmark, style = ts(64, 700, Palette.text, tracking = -0.025f))
                    Txt(androidx.compose.ui.res.stringResource(com.xingxuan.tv.R.string.brand_suffix), ts(52, 600, Palette.text.copy(alpha = 0.90f), tracking = 0.02f), Modifier.padding(top = 2.dp))
                }
                Txt(
                    androidx.compose.ui.res.stringResource(com.xingxuan.tv.R.string.splash_slogan),
                    ts(26, 500, Color(0x943C3C43), tracking = 0.15f),
                    Modifier.graphicsLayer {
                        alpha = sloganP
                        translationX = (-18).dp.toPx() * (1f - sloganP)
                    },
                )
            }
        }
    }
}

/**
 * Parts-level vector Canvas renderer for TVBee 市场 (Proposal 15 · 120×120 logical grid).
 * Pre-builds all reusable Path/Brush objects once to keep every animation frame allocation-free.
 */
@Composable
private fun MarketSplashIcon(ms: Float, modifier: Modifier = Modifier) {
    val geometry = remember { MarketIconGeometry() }

    Canvas(modifier) {
        val s = minOf(size.width, size.height) / 120f
        if (s <= 0f) return@Canvas

        scale(s, s, pivot = Offset.Zero) {
            // 1. Expanding rounded starlight rings behind icon (720..1860ms)
            drawExpandingRing(norm(ms, 720f, 1680f), Color(0xFF6366F1), 0.72f)
            drawExpandingRing(norm(ms, 880f, 1860f), Color(0xFFFFB800), 0.56f)

            // 2. Shooting starlight arc streak (20..560ms)
            val st = norm(ms, 20f, 560f)
            if (st in 0.001f..0.999f) {
                val a = if (st < 0.38f) st / 0.38f else (1f - st) / 0.62f
                val tx = -108f + st * 172f
                val ty = 78f - st * 44f
                val sx = if (st < 0.38f) 0.16f + (st / 0.38f) * 0.92f else 1.08f - ((st - 0.38f) / 0.62f) * 0.88f
                withTransform({
                    translate(tx, ty)
                    rotate(-18f, Offset.Zero)
                    scale(sx, 1f, Offset.Zero)
                }) {
                    drawRoundRect(
                        brush = geometry.trailBrush,
                        topLeft = Offset(0f, -2.6f),
                        size = Size(138f, 5.2f),
                        cornerRadius = CornerRadius(2.6f, 2.6f),
                        alpha = a.coerceIn(0f, 1f) * 0.92f,
                    )
                }
            }

            // 3. Restrained 4-point starlight dust particles popping around micro-badge (740..1580ms)
            if (!Perf.lite) {
                drawSparkStar(geometry.unitStarPath, norm(ms, 740f, 1520f), 94f, 88f, 34f, -32f, 5.8f, 45f, Color(0xFFFFD038))
                drawSparkStar(geometry.unitStarPath, norm(ms, 780f, 1560f), 98f, 94f, 38f, 10f, 4.4f, -40f, Color(0xFF818CF8))
                drawSparkDot(norm(ms, 800f, 1540f), 92f, 98f, 14f, 32f, 3.0f, Color(0xFF6366F1))
                drawSparkStar(geometry.unitStarPath, norm(ms, 760f, 1580f), 84f, 96f, -24f, 28f, 4.2f, 60f, Color(0xFF1D1D1F).copy(alpha = 0.28f))
                drawSparkDot(norm(ms, 840f, 1580f), 92f, 82f, 10f, -38f, 2.8f, Color(0xFFA5B4FC))
            }

            // 4. Icon root entrance (50..680ms) with smooth lift + gentle settle
            val enter = norm(ms, 50f, 680f)
            val rootAlpha = norm(ms, 50f, 220f)
            if (rootAlpha <= 0f) return@scale

            val ePos = easeOutCubic(enter)
            val eScale = if (enter < 0.64f) {
                0.64f + easeOutCubic(enter / 0.64f) * 0.405f
            } else {
                1.045f - easeOutCubic((enter - 0.64f) / 0.36f) * 0.045f
            }
            val eRot = if (enter < 0.64f) {
                -5f + easeOutCubic(enter / 0.64f) * 6.2f
            } else {
                1.2f - easeOutCubic((enter - 0.64f) / 0.36f) * 1.2f
            }

            withTransform({
                translate(0f, 18f * (1f - ePos))
                scale(eScale, eScale, Offset(60f, 60f))
                rotate(eRot, Offset(60f, 60f))
            }) {
                // Honey gold rounded plate + inner glass highlight border
                drawRoundRect(
                    brush = geometry.plateBrush,
                    topLeft = Offset(4f, 4f),
                    size = Size(112f, 112f),
                    cornerRadius = CornerRadius(28f, 28f),
                    alpha = rootAlpha,
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.34f * rootAlpha),
                    topLeft = Offset(4.75f, 4.75f),
                    size = Size(110.5f, 110.5f),
                    cornerRadius = CornerRadius(27.25f, 27.25f),
                    style = Stroke(width = 1.5f),
                )

                // 5. Twin geometric white wings unfolding staggered (280..900ms)
                drawWing(norm(ms, 280f, 840f), cx = 44f, cy = 37f, pivot = Offset(48f, 46f), dir = -1f, baseAlpha = rootAlpha)
                drawWing(norm(ms, 340f, 900f), cx = 76f, cy = 37f, pivot = Offset(72f, 46f), dir = 1f, baseAlpha = 0.86f * rootAlpha)

                // 6. Obsidian-brown capsule bee body
                drawRoundRect(
                    color = Color(0xFF1A130B),
                    topLeft = Offset(24f, 42f),
                    size = Size(72f, 50f),
                    cornerRadius = CornerRadius(25f, 25f),
                    alpha = rootAlpha,
                )

                // 7. Signature honey bee stripe sliding up inside body clip (340..720ms)
                val stripeP = easeOutCubic(norm(ms, 340f, 720f))
                if (stripeP > 0f) {
                    clipPath(geometry.bodyClipPath) {
                        translate(0f, 14f * (1f - stripeP)) {
                            drawRect(
                                color = Color(0xFFFFB800),
                                topLeft = Offset(35.5f, 42f),
                                size = Size(9.5f, 50f),
                                alpha = stripeP * rootAlpha,
                            )
                        }
                    }
                }

                // 8. Curated honey-gold 4-point star blooming with twist (420..940ms)
                val starP = norm(ms, 420f, 940f)
                if (starP > 0f) {
                    val sScale = 0.28f + 0.72f * easeOutBack(starP)
                    val sRot = -32f * (1f - easeOutCubic(starP))
                    withTransform({
                        scale(sScale, sScale, Offset(58.5f, 67f))
                        rotate(sRot, Offset(58.5f, 67f))
                    }) {
                        drawPath(geometry.mainStarPath, Color(0xFFFFB800), alpha = norm(ms, 420f, 620f) * rootAlpha)
                    }
                }

                // Companion starlight indigo glint popping in (540..980ms)
                val subP = norm(ms, 540f, 980f)
                if (subP > 0f) {
                    val subScale = easeOutBack(subP).coerceAtLeast(0f)
                    val subRot = -45f * (1f - easeOutCubic(subP))
                    withTransform({
                        scale(subScale, subScale, Offset(67.2f, 55.2f))
                        rotate(subRot, Offset(67.2f, 55.2f))
                    }) {
                        drawPath(geometry.subStarPath, Color(0xFFA5B4FC), alpha = norm(ms, 540f, 720f) * rootAlpha)
                    }
                }

                // 9. Expressive bright eye with playful quick blink (640..940ms)
                val blink = norm(ms, 640f, 940f)
                val eyeScaleY = if (blink in 0.001f..0.999f) 1f - 0.88f * sin(blink * PI.toFloat()) else 1f
                scale(1f, eyeScaleY, pivot = Offset(79f, 63f)) {
                    drawCircle(Color.White, radius = 6f, center = Offset(79f, 63f), alpha = rootAlpha)
                    drawCircle(Color(0xFF1A130B), radius = 2f, center = Offset(81f, 61f), alpha = rootAlpha)
                }

                // 10. Diagonal 45-deg glass sheen sweep across icon plate (1460..2120ms)
                val sh = norm(ms, 1460f, 2120f)
                if (sh in 0.001f..0.999f) {
                    val shAlpha = sin(sh * PI.toFloat()) * 0.56f
                    clipPath(geometry.cardClipPath) {
                        withTransform({
                            translate(-55f + sh * 210f, 0f)
                            rotate(18f, Offset(22f, 60f))
                        }) {
                            drawRect(
                                brush = geometry.sheenBrush,
                                topLeft = Offset(0f, -20f),
                                size = Size(44f, 160f),
                                alpha = shAlpha,
                            )
                        }
                    }
                }

                // 11. Bottom-right Starlight Indigo Store micro-badge pop (660..1140ms)
                val bp = norm(ms, 660f, 1140f)
                if (bp > 0f) {
                    val bs = easeOutBack(bp).coerceAtLeast(0f)
                    scale(bs, bs, pivot = Offset(92f, 91f)) {
                        drawCircle(Color(0xFFF59E0B), radius = 18f, center = Offset(92f, 91f), alpha = rootAlpha)
                        drawCircle(geometry.badgeBrush, radius = 15f, center = Offset(92f, 91f), alpha = rootAlpha)

                        // Store tote handle
                        drawPath(
                            path = geometry.bagHandlePath,
                            color = Color.White,
                            alpha = rootAlpha,
                            style = Stroke(width = 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        // Store bag body
                        drawPath(geometry.bagBodyPath, Color.White, alpha = rootAlpha)
                        // Anchor rivets
                        drawCircle(Color(0xFFC7D2FE), radius = 0.85f, center = Offset(89.0f, 88.8f), alpha = rootAlpha)
                        drawCircle(Color(0xFFC7D2FE), radius = 0.85f, center = Offset(95.0f, 88.8f), alpha = rootAlpha)

                        // Negative-space curated 4-point star twinkling inside bag (840..1240ms)
                        val msp = norm(ms, 840f, 1240f)
                        if (msp > 0f) {
                            val msScale = (0.3f + 0.7f * easeOutBack(msp)).coerceAtLeast(0f)
                            val msRot = -30f * (1f - easeOutCubic(msp))
                            withTransform({
                                scale(msScale, msScale, Offset(92f, 93.4f))
                                rotate(msRot, Offset(92f, 93.4f))
                            }) {
                                drawPath(geometry.bagStarPath, Color(0xFF4338CA), alpha = norm(ms, 840f, 1020f) * rootAlpha)
                            }
                        }
                    }
                }
            }
        }
    }
}

private class MarketIconGeometry {
    val plateBrush = Brush.verticalGradient(0f to Color(0xFFFFD038), 1f to Color(0xFFF59E0B), startY = 4f, endY = 116f)
    val badgeBrush = Brush.linearGradient(0f to Color(0xFF6366F1), 1f to Color(0xFF3730A3), start = Offset(77f, 76f), end = Offset(107f, 106f))
    val trailBrush = Brush.horizontalGradient(
        0f to Color.Transparent,
        0.52f to Color(0xE6818CF8),
        1f to Color(0xFFFFD038),
        startX = 0f, endX = 138f,
    )
    val sheenBrush = Brush.horizontalGradient(
        0f to Color.Transparent,
        0.5f to Color(0xAAFFFFFF),
        1f to Color.Transparent,
        startX = 0f, endX = 44f,
    )

    val cardClipPath = Path().apply { addRoundRect(RoundRect(Rect(4f, 4f, 116f, 116f), CornerRadius(28f, 28f))) }
    val bodyClipPath = Path().apply { addRoundRect(RoundRect(Rect(24f, 42f, 96f, 92f), CornerRadius(25f, 25f))) }

    // 4-point curated star centered at (58.5, 67), outer radius 11.8
    val mainStarPath = fourPointStar(cx = 58.5f, cy = 67f, r = 11.8f, k = 2.8f)
    // Companion indigo star glint centered at (67.2, 55.2), outer radius 3.4
    val subStarPath = fourPointStar(cx = 67.2f, cy = 55.2f, r = 3.4f, k = 0.9f)
    // Negative-space 4-point star centered at (92, 93.4), outer radius 3.8
    val bagStarPath = fourPointStar(cx = 92f, cy = 93.4f, r = 3.8f, k = 0.95f)
    // Reusable unit 4-point star at (0, 0) for starlight burst sparks
    val unitStarPath = fourPointStar(cx = 0f, cy = 0f, r = 1f, k = 0.28f)

    // Store tote handle: M89.0 86.8 V85.2 A3.0 3.0 0 0 1 95.0 85.2 V86.8
    val bagHandlePath = Path().apply {
        moveTo(89.0f, 86.8f)
        lineTo(89.0f, 85.2f)
        arcTo(Rect(89.0f, 82.2f, 95.0f, 88.2f), startAngleDegrees = 180f, sweepAngleDegrees = 180f, forceMoveTo = false)
        lineTo(95.0f, 86.8f)
    }

    // Tall tapered store shopping bag body matching tvbee-15-neo-mascot-market.svg
    val bagBodyPath = Path().apply {
        moveTo(86.2f, 86.6f)
        lineTo(97.8f, 86.6f)
        cubicTo(98.7f, 86.6f, 99.4f, 87.3f, 99.5f, 88.2f)
        lineTo(100.4f, 97.2f)
        cubicTo(100.5f, 98.3f, 99.6f, 99.2f, 98.5f, 99.2f)
        lineTo(85.5f, 99.2f)
        cubicTo(84.4f, 99.2f, 83.5f, 98.3f, 83.6f, 97.2f)
        lineTo(84.5f, 88.2f)
        cubicTo(84.6f, 87.3f, 85.3f, 86.6f, 86.2f, 86.6f)
        close()
    }
}

private fun fourPointStar(cx: Float, cy: Float, r: Float, k: Float): Path = Path().apply {
    moveTo(cx, cy - r)
    quadraticTo(cx + k, cy - k, cx + r, cy)
    quadraticTo(cx + k, cy + k, cx, cy + r)
    quadraticTo(cx - k, cy + k, cx - r, cy)
    quadraticTo(cx - k, cy - k, cx, cy - r)
    close()
}

private fun DrawScope.drawWing(t: Float, cx: Float, cy: Float, pivot: Offset, dir: Float, baseAlpha: Float) {
    if (t <= 0f) return
    val p = easeOutBack(t)
    val a = (t / 0.35f).coerceIn(0f, 1f) * baseAlpha
    val sc = (0.76f + 0.24f * p).coerceAtLeast(0f)
    val dy = 7f * (1f - easeOutCubic(t)) - if (t in 0.2f..0.85f) 2.5f * sin(((t - 0.2f) / 0.65f) * PI.toFloat()) else 0f
    val rot = dir * 12f * sin(t * PI.toFloat()) * (1f - t * 0.5f)
    withTransform({
        translate(0f, dy)
        rotate(rot, pivot)
        scale(sc, sc, pivot)
    }) {
        drawCircle(Color.White, radius = 14f, center = Offset(cx, cy), alpha = a)
    }
}

private fun DrawScope.drawExpandingRing(t: Float, color: Color, maxAlpha: Float) {
    if (t <= 0.001f || t >= 0.999f) return
    val p = easeOutCubic(t)
    val sc = 0.94f + p * 0.74f
    val a = (1f - p) * maxAlpha
    val half = 56f * sc
    drawRoundRect(
        color = color.copy(alpha = a.coerceIn(0f, 1f)),
        topLeft = Offset(60f - half, 60f - half),
        size = Size(half * 2f, half * 2f),
        cornerRadius = CornerRadius(28f * sc, 28f * sc),
        style = Stroke(width = 2.2f),
    )
}

private fun DrawScope.drawSparkStar(
    unitStar: Path, t: Float, sx: Float, sy: Float, dx: Float, dy: Float, size: Float, rotDeg: Float, color: Color,
) {
    if (t <= 0.001f || t >= 0.999f) return
    val p = easeOutCubic(t)
    val a = if (t < 0.26f) t / 0.26f else (1f - t) / 0.74f
    val sc = size * (0.3f + 0.8f * p)
    withTransform({
        translate(sx + dx * p, sy + dy * p)
        rotate(rotDeg * p, Offset.Zero)
        scale(sc, sc, Offset.Zero)
    }) {
        drawPath(unitStar, color, alpha = a.coerceIn(0f, 1f))
    }
}

private fun DrawScope.drawSparkDot(t: Float, sx: Float, sy: Float, dx: Float, dy: Float, r: Float, color: Color) {
    if (t <= 0.001f || t >= 0.999f) return
    val p = easeOutCubic(t)
    val a = if (t < 0.26f) t / 0.26f else (1f - t) / 0.74f
    drawCircle(color, radius = r * (0.4f + 0.6f * p), center = Offset(sx + dx * p, sy + dy * p), alpha = a.coerceIn(0f, 1f))
}

private fun norm(ms: Float, start: Float, end: Float): Float =
    ((ms - start) / (end - start)).coerceIn(0f, 1f)

private fun easeOutCubic(t: Float): Float {
    val u = 1f - t
    return 1f - u * u * u
}

private fun easeOutBack(t: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val x = t - 1f
    return 1f + c3 * x * x * x + c1 * x * x
}

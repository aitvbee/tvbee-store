@file:OptIn(ExperimentalFoundationApi::class)

package com.xingxuan.tv.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xingxuan.tv.R
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.AppLang
import com.xingxuan.tv.data.AppLocale
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.xingxuan.tv.data.Collection
import com.xingxuan.tv.data.Featured
import com.xingxuan.tv.data.formatSize
import com.xingxuan.tv.install.InstallState
import kotlin.math.ceil

// ------------------------------------------------------------------ text

@Composable
fun Txt(
    text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE, color: Color? = null,
) {
    BasicText(
        text, modifier, style = if (color != null) style.copy(color = color) else style,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, softWrap = maxLines != 1,
    )
}

/** Text whose colour is animated: [color] is read at draw time, so a fade never re-composes or re-lays-out the text. */
@Composable
fun Txt(text: String, style: androidx.compose.ui.text.TextStyle, color: ColorProducer, modifier: Modifier = Modifier, maxLines: Int = 1) {
    BasicText(
        text, modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        softWrap = maxLines != 1, color = color,
    )
}

/** 4-point curated brand star directly matching the TVBee little-bee chest emblem. */
@Composable
fun BrandSparkle(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    val path = remember {
        androidx.compose.ui.graphics.Path().apply {
            moveTo(12f, 1.5f)
            quadraticTo(14.3f, 9.7f, 22.5f, 12f)
            quadraticTo(14.3f, 14.3f, 12f, 22.5f)
            quadraticTo(9.7f, 14.3f, 1.5f, 12f)
            quadraticTo(9.7f, 9.7f, 12f, 1.5f)
            close()
        }
    }
    Canvas(modifier.size(size)) {
        val s = this.size.width / 24f
        scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color)
        }
    }
}

@Composable
fun SectionTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, sparkle: Color? = null) {
    Row(modifier.padding(horizontal = 120.dp), verticalAlignment = Alignment.Bottom) {
        if (sparkle != null) {
            BrandSparkle(sparkle, 22.dp, Modifier.padding(end = 10.dp, bottom = 7.dp))
        }
        Txt(title, ts(34, 600))
        if (subtitle != null) {
            Spacer(Modifier.width(18.dp))
            Txt(subtitle, ts(24, 400, Palette.tertiary), Modifier.padding(bottom = 3.dp))
        }
    }
}

// ------------------------------------------------------------------ shelves

/** A horizontal shelf that remembers its last focused item and never lets a tile touch the screen edge. */
@Composable
fun Shelf(
    title: String?, subtitle: String? = null, gap: Dp = 48.dp, topGap: Dp = 30.dp, sparkle: Color? = null,
    state: LazyListState = rememberLazyListState(), restoreFocus: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            SectionTitle(title, subtitle, sparkle = sparkle)
            Spacer(Modifier.height(topGap))
        }
        val pad = with(LocalDensity.current) { 120.dp.toPx() }
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(pad) { RowBringIntoView(pad) }) {
            LazyRow(
                Modifier.fillMaxWidth().then(if (restoreFocus) Modifier.focusRestorer() else Modifier),
                state = state,
                contentPadding = PaddingValues(horizontal = 120.dp, vertical = 34.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
                content = content,
            )
        }
    }
}

/**
 * Renders an app's 16:10 tile artwork: bundled/banner tiles fill edge-to-edge; remote square icons (ZNDS)
 * are composited live onto a two-tone diagonal gradient derived from the icon's dominant colour.
 * Uses explicit design dimensions + [rememberSizedRequest] to avoid BoxWithConstraints subcomposition
 * and full-resolution bitmap decodes during fast LazyRow/LazyColumn scrolling.
 */
@Composable
fun AppTileArtwork(
    app: AppEntry,
    modifier: Modifier = Modifier,
    iconFraction: Float = 0.62f,
    widthDp: Int = 400,
    heightDp: Int = 250,
) {
    val bgBrush = remember(app.color, app.colorDark, app.isRemoteIconTile) {
        val c = parseColor(app.color)
        val d = parseColor(app.colorDark)
        Brush.linearGradient(
            if (app.isRemoteIconTile) listOf(c, d) else listOf(d, c.copy(alpha = 0.72f)),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }
    if (!app.isRemoteIconTile) {
        Box(modifier.background(bgBrush)) {
            if (app.tileUri.isNotEmpty()) {
                var retry by remember(app.tileUri) { androidx.compose.runtime.mutableIntStateOf(0) }
                val baseReq = rememberSizedRequest(app.tileUri, widthDp, heightDp)
                val req = remember(baseReq, retry) {
                    if (retry == 0) baseReq else baseReq.newBuilder().memoryCacheKey("${app.tileUri}#r$retry").build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = app.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { err ->
                        android.util.Log.w("TileImg", "load failed(${app.id}, retry=$retry): ${app.tileUri}", err.result.throwable)
                        if (retry < 1) retry += 1
                    },
                )
            }
        }
        return
    }
    Box(modifier.background(bgBrush), contentAlignment = Alignment.Center) {
        if (app.tileUri.isNotEmpty()) {
            val iconDp = (minOf(widthDp, heightDp) * iconFraction).toInt().coerceAtLeast(32)
            val iconSize = iconDp.dp
            var retry by remember(app.tileUri) { androidx.compose.runtime.mutableIntStateOf(0) }
            val baseReq = rememberSizedRequest(app.tileUri, iconDp, iconDp)
            val req = remember(baseReq, retry) {
                if (retry == 0) baseReq else baseReq.newBuilder().memoryCacheKey("${app.tileUri}#r$retry").build()
            }
            AsyncImage(
                model = req,
                contentDescription = app.name,
                modifier = Modifier
                    .size(iconSize)
                    .clip(RoundedCornerShape((iconDp * 0.22f).dp)),
                contentScale = ContentScale.Crop,
                onError = { err ->
                    android.util.Log.w("TileImg", "icon load failed(${app.id}, retry=$retry): ${app.tileUri}", err.result.throwable)
                    if (retry < 1) retry += 1
                },
            )
        }
    }
}

private val TileTagShape = RoundedCornerShape(8.dp)
private val BannerShape = RoundedCornerShape(20.dp)
private val BannerFallbackTileShape = RoundedCornerShape(18.dp)
private val BannerBadgeShape = RoundedCornerShape(7.dp)
private val CollectionCardShape = RoundedCornerShape(22.dp)
private val CollectionFanShape = RoundedCornerShape(12.dp)
private val SoftCardShape = RoundedCornerShape(22.dp)

/** The tvOS app tile: 16:10 artwork, name + caption that slide down and brighten on focus. */
@Composable
fun AppTile(
    app: AppEntry,
    key: String,
    width: Dp = 400.dp,
    caption: String = app.categoryLabel,
    rank: Int? = null,
    badge: Boolean = false,
    tag: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val nav = LocalNav.current
    var focused by remember { mutableStateOf(false) }
    // Single 0→1 animation drives BOTH the card lift/rim AND the label slide/brighten.
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "tile")
    val nameColor = remember { ColorProducer { lerp(Palette.secondary, Palette.text, p.value) } }
    val captionColor = remember { ColorProducer { lerp(Palette.secondary, Palette.text, p.value).let { it.copy(alpha = it.alpha * 0.8f) } } }
    val corner = width * 0.04f
    val cardShape = remember(corner) { RoundedCornerShape(corner) }
    Column(Modifier.width(width)) {
        LiftCardCore(
            modifier = modifier.returnFocus(key).width(width).height(width * 0.625f),
            shape = cardShape,
            cornerRadius = corner,
            focusedScale = 1.14f,
            progress = { p.value },
            focused = focused,
            onFocusChange = { focused = it; if (it) nav.prefetch(app) },
            onLongClick = { nav.menu(app) },
            onClick = onClick ?: { nav.openApp(app, key) },
        ) {
            AppTileArtwork(
                app,
                Modifier.fillMaxSize(),
                widthDp = width.value.toInt(),
                heightDp = (width.value * 0.625f).toInt(),
            )
            if (tag != null) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(14.dp)
                        .background(Color(0xA612151C), TileTagShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Txt(tag, ts(16, 600, Color.White), maxLines = 1)
                }
            }
            if (badge) {
                Box(Modifier.align(Alignment.TopEnd).padding(14.dp).size(16.dp).background(Palette.systemBlue, CircleShape))
            }
        }
        // Own layer: when the shelf scrolls or the label slides, only this layer moves — the text isn't re-recorded.
        Row(Modifier.padding(top = 20.dp).graphicsLayer { translationY = 22.dp.toPx() * p.value }) {
            if (rank != null) {
                Txt("$rank", LabelRank, nameColor, Modifier.padding(end = 14.dp))
            }
            Column {
                Txt(app.name, LabelName, nameColor)
                Txt(caption, LabelCaption, captionColor, Modifier.padding(top = 4.dp))
            }
        }
    }
}

private val LabelRank = ts(26, 600)
private val LabelName = ts(26, 500)
private val LabelCaption = ts(22, 400)

// ------------------------------------------------------------------ buttons

/**
 * The white focus pill behind a button or tab, with its shadow, in a layer of its own whose alpha is [progress]: the
 * shadow fades with the fill. A see-through white with a full-strength shadow under it reads as a grey pill mid-fade.
 */
@Composable
fun BoxScope.FocusFill(progress: () -> Float, elevation: Dp) {
    Box(
        Modifier.matchParentSize().graphicsLayer {
            alpha = progress()
            shadowElevation = elevation.toPx()
            shape = CircleShape; clip = true
        }
            .background(Palette.focus),
    )
}

/** Capsule button: black-8% at rest, white + lift + shadow when focused. */
@Composable
fun PillButton(
    text: String? = null,
    modifier: Modifier = Modifier,
    minWidth: Dp = 0.dp,
    height: Dp = 80.dp,
    /** Set for one of a group of choices (a segmented switch, an option row): null is a plain button. */
    selected: Boolean? = null,
    enabled: Boolean = true,
    onFocus: (Boolean) -> Unit = {},
    icon: (@Composable (Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(260, easing = TvEase), label = "pill")
    // No grey pill at rest: only focus fills a button (white, faded in with the lift). In a group of choices the
    // chosen one is marked by its darker label.
    val fg = when {
        !enabled -> Palette.tertiary
        focused -> Palette.onFocus
        selected == false -> Palette.tabIdle
        else -> Palette.text
    }
    Box(
        modifier
            .tvClickable(
                scale = { 1f + 0.11f * p.value },
                onFocus = { focused = it; onFocus(it) }, onClick = { if (enabled) onClick() },
            )
            .height(height)
            .widthIn(min = maxOf(minWidth, height)),
        contentAlignment = Alignment.Center,
    ) {
        FocusFill({ p.value }, 18.dp)
        // The padding sits on the label, not the button: FocusFill matches the button's content box.
        Row(
            Modifier.padding(horizontal = if (text == null) 0.dp else height * 0.62f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            icon?.invoke(fg)
            if (text != null) Txt(text, ts((height.value * 0.36f).toInt(), 600, fg), maxLines = 1)
        }
        if (selected == true && !focused) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .width(18.dp)
                    .height(3.dp)
                    .background(Palette.honey, CircleShape),
            )
        }
    }
}

private enum class GetButtonPhase { Idle, Connecting, Downloading, Verifying, Installing }

/**
 * The App Store "Get" button and the states it walks through. It is always the same capsule (one focus
 * node), so focus stays put while it morphs smoothly into a warm-porcelain & honey-gold liquid progress
 * vessel, a starlight-indigo security verifier, and back.
 */
@Composable
fun GetButton(state: InstallState?, modifier: Modifier = Modifier, onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val phase = when (state) {
        is InstallState.Downloading -> if (state.bytes == 0L) GetButtonPhase.Connecting else GetButtonPhase.Downloading
        InstallState.Verifying -> GetButtonPhase.Verifying
        InstallState.Installing -> GetButtonPhase.Installing
        else -> GetButtonPhase.Idle
    }
    val active = phase != GetButtonPhase.Idle
    val enabled = state !is InstallState.Incompatible

    val focusP = animateFloatAsState(if (focused) 1f else 0f, tween(260, easing = TvEase), label = "getFocus")
    val activeP = animateFloatAsState(if (active) 1f else 0f, tween(320, easing = TvEase), label = "getActive")
    val width = animateDpAsState(if (active) 336.dp else 260.dp, tween(340, easing = TvEase), label = "getWidth")

    // Cache latest download snapshot so the 140ms exit crossfade never flashes 0% on completion/cancel.
    var lastDl by remember { mutableStateOf<InstallState.Downloading?>(null) }
    if (state is InstallState.Downloading) lastDl = state

    // Smooth 60fps progress interpolation; snaps back cleanly on fresh downloads or cancellation.
    val smoothProgress = remember { Animatable(0f) }
    LaunchedEffect(state) {
        when {
            state is InstallState.Downloading && state.bytes > 0L && !state.indeterminate -> {
                val target = state.progress.coerceIn(0f, 1f)
                if (target < smoothProgress.value) smoothProgress.snapTo(target)
                else smoothProgress.animateTo(target, tween(280, easing = FastOutSlowInEasing))
            }
            state == InstallState.Verifying || state == InstallState.Installing -> Unit
            else -> smoothProgress.snapTo(0f)
        }
    }

    val idleFg = when {
        !enabled -> Palette.tertiary
        focused -> Palette.onFocus
        else -> Palette.text
    }

    Box(
        modifier
            .tvClickable(
                scale = { 1f + 0.075f * focusP.value },
                onFocus = { focused = it; onFocus(it) },
                enabled = true,
                onClick = { if (enabled) onClick() },
            )
            .height(80.dp)
            .layout { child, constraints ->
                val w = constraints.constrainWidth(width.value.roundToPx())
                val placeable = child.measure(constraints.copy(minWidth = w, maxWidth = w))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Capsule shadow + porcelain vessel + clipped liquid fill + crisp glass rim
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val lift = focusP.value
                    val activation = activeP.value
                    alpha = maxOf(lift, activation)
                    val idleElev = 18.dp.toPx() * lift
                    val activeElev = if (Perf.lite) 0f else (6.dp + 16.dp * lift).toPx()
                    shadowElevation = idleElev + (activeElev - idleElev) * activation
                    shape = CircleShape
                    clip = true
                }
                .drawWithCache {
                    val stroke = Stroke(ceil(1.6.dp.toPx()))
                    val inset = stroke.width / 2f
                    val outline = Size(size.width - stroke.width, size.height - stroke.width)
                    onDrawWithContent {
                        val fill = if (activeP.value > 0.01f) {
                            lerp(Color(0xF5EFEAE0), Palette.focus, focusP.value)
                        } else Palette.focus
                        drawRect(fill)
                        drawContent()
                        if (active && !focused) {
                            val rim = if (phase == GetButtonPhase.Verifying) Palette.indigo.copy(alpha = 0.28f) else Color(0x281A130B)
                            drawRoundRect(rim, Offset(inset, inset), outline, CornerRadius(outline.minDimension / 2f), style = stroke)
                        }
                    }
                },
        ) {
            if (active) {
                DownloadVesselFill(
                    phase = phase,
                    indeterminate = (state as? InstallState.Downloading)?.indeterminate == true,
                    smoothProgress = { smoothProgress.value },
                    focused = { focusP.value },
                    modifier = Modifier.matchParentSize(),
                )
            }
        }

        // Foreground content with calm phase-level crossfade (never re-triggered by per-byte ticks)
        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(tween(240, easing = TvEase), initialScale = 0.94f)) togetherWith
                    (fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.96f))
            },
            label = "getPhase",
        ) { p ->
            when (p) {
                GetButtonPhase.Idle -> {
                    val label = when (state) {
                        is InstallState.Installed -> if (state.update) {
                            stringResource(R.string.action_update)
                        } else {
                            stringResource(R.string.action_open)
                        }
                        is InstallState.Incompatible -> stringResource(R.string.action_unsupported)
                        is InstallState.Failed -> stringResource(R.string.action_retry)
                        else -> stringResource(R.string.action_get)
                    }
                    val dot = state is InstallState.Installed && state.update
                    val retry = state is InstallState.Failed
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (dot) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(Palette.systemBlue))
                        } else if (retry) {
                            RetryIcon(idleFg, size = 24.dp)
                        }
                        Txt(label, ts(29, 600, idleFg), maxLines = 1)
                    }
                }

                GetButtonPhase.Connecting -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        OrbitalArcLoader(
                            color = Palette.espresso,
                            trackColor = Palette.espresso.copy(alpha = 0.14f),
                            size = 28.dp,
                        )
                        Txt(stringResource(R.string.phase_connecting), ts(26, 600, Palette.espresso, tracking = 0.01f), maxLines = 1)
                    }
                }

                GetButtonPhase.Downloading -> {
                    val dl = (state as? InstallState.Downloading) ?: lastDl
                    val isIndeterminate = dl?.indeterminate == true
                    val pctText = if (isIndeterminate) {
                        formatSize(dl.bytes)
                    } else {
                        "${((dl?.progress ?: 0f) * 100f).toInt().coerceIn(0, 100)}%"
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            StopProgressBadge(
                                progress = { smoothProgress.value },
                                indeterminate = isIndeterminate,
                                focused = focused,
                            )
                            Txt(stringResource(R.string.phase_downloading), ts(24, 600, Palette.espresso.copy(alpha = 0.90f)), maxLines = 1)
                        }
                        Txt(
                            pctText,
                            ts(if (isIndeterminate) 24 else 28, if (isIndeterminate) 600 else 700, Palette.espresso, tracking = -0.02f)
                                .copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    }
                }

                GetButtonPhase.Verifying -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        StarlightVerifyIcon(size = 30.dp)
                        Txt(stringResource(R.string.phase_verifying), ts(25, 600, Color(0xFF1E1B4B)), maxLines = 1)
                    }
                }

                GetButtonPhase.Installing -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        OrbitalArcLoader(
                            color = Palette.espresso,
                            trackColor = Palette.espresso.copy(alpha = 0.16f),
                            size = 28.dp,
                        )
                        Txt(stringResource(R.string.phase_installing), ts(26, 600, Palette.espresso), maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Clipped liquid fill canvas inside the active [GetButton] capsule.
 * Only composed while downloading / verifying / installing, so zero infinite animations tick at rest.
 */
@Composable
private fun DownloadVesselFill(
    phase: GetButtonPhase,
    indeterminate: Boolean,
    smoothProgress: () -> Float,
    focused: () -> Float,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "vessel")
    val wave = infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing)),
        label = "wave",
    )
    val pulse = infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )

    Canvas(modifier) {
        val f = focused()
        when {
            phase == GetButtonPhase.Connecting || (phase == GetButtonPhase.Downloading && indeterminate) -> {
                // Soft warm honey wash + gliding liquid-gold wave
                drawRect(Palette.honey.copy(alpha = 0.11f + 0.05f * f))
                val bandW = size.width * 0.56f
                val x = -bandW + (size.width + bandW) * wave.value
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.28f to Color(0x80FFE066),
                        0.52f to Color(0xC8FFB800),
                        0.76f to Color(0x80FFE066),
                        1f to Color.Transparent,
                        startX = x,
                        endX = x + bandW,
                    ),
                )
                if (!Perf.lite) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.34f),
                            0.46f to Color.Transparent,
                        ),
                    )
                }
            }

            phase == GetButtonPhase.Downloading -> {
                // Subtle warm recessed channel behind unfilled area
                drawRect(Color(0x0D1A130B))
                val p = smoothProgress().coerceIn(0f, 1f)
                val fillW = (size.width * p).coerceAtLeast(if (p > 0f) 10.dp.toPx() else 0f).coerceAtMost(size.width)
                val fillAlpha = 0.84f + 0.16f * f
                if (fillW > 0.5f) {
                    clipRect(right = fillW) {
                        val gradEnd = maxOf(fillW, size.width * 0.36f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color(0xFFFFF0B3),
                                0.55f to Color(0xFFFFD43B),
                                1f to Color(0xFFF5A600),
                                startX = 0f,
                                endX = gradEnd,
                            ),
                            alpha = fillAlpha,
                        )
                        if (!Perf.lite) {
                            // Top curved liquid-glass highlight
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.38f),
                                    0.46f to Color.Transparent,
                                ),
                            )
                            // Calm periodic specular sheen sweeping across the honey liquid
                            if (fillW > 36.dp.toPx() && wave.value < 0.68f) {
                                val st = wave.value / 0.68f
                                val sheenW = 84.dp.toPx()
                                val sx = -sheenW + (fillW + sheenW) * st
                                drawRect(
                                    Brush.horizontalGradient(
                                        0f to Color.Transparent,
                                        0.5f to Color.White.copy(alpha = 0.36f),
                                        1f to Color.Transparent,
                                        startX = sx,
                                        endX = sx + sheenW,
                                    ),
                                )
                            }
                        }
                    }
                    // Luminous frontier meniscus right at the advancing progress edge
                    if (p in 0.02f..0.985f && !Perf.lite) {
                        val glowW = minOf(22.dp.toPx(), fillW)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color.Transparent,
                                0.72f to Color(0x66FFF8DC),
                                1f to Color(0xCCFFFFFF),
                                startX = fillW - glowW,
                                endX = fillW,
                            ),
                            topLeft = Offset(fillW - glowW, 0f),
                            size = Size(glowW, size.height),
                        )
                    }
                }
            }

            phase == GetButtonPhase.Verifying -> {
                // Starlight Indigo porcelain wash + cryptographic ping-pong light scan
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color(0xFFF0F1FF), Color(0xFFE0E4FF), Color(0xFFF0F1FF)),
                    ),
                )
                if (!Perf.lite) {
                    val beamW = size.width * 0.38f
                    val bx = (size.width - beamW) * pulse.value
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.38f to Palette.indigo.copy(alpha = 0.22f),
                            0.5f to Color.White.copy(alpha = 0.72f),
                            0.62f to Palette.indigo.copy(alpha = 0.22f),
                            1f to Color.Transparent,
                            startX = bx,
                            endX = bx + beamW,
                        ),
                    )
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.42f),
                            0.45f to Color.Transparent,
                        ),
                    )
                }
            }

            phase == GetButtonPhase.Installing -> {
                // Calm breathing golden champagne glow indicating system handoff
                val a = 0.74f + 0.26f * pulse.value
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFFFFF2BD), Color(0xFFFFDA5C), Color(0xFFFFC124)),
                    ),
                    alpha = a,
                )
                if (!Perf.lite) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.36f),
                            0.45f to Color.Transparent,
                        ),
                    )
                }
            }

            else -> Unit
        }
    }
}

/** Jewel-scale 34dp tactile stop-ring badge inside the downloading capsule. */
@Composable
private fun StopProgressBadge(progress: () -> Float, indeterminate: Boolean, focused: Boolean) {
    val spin = if (indeterminate) {
        rememberInfiniteTransition(label = "stopSpin").animateFloat(
            0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "a",
        )
    } else null

    Canvas(Modifier.size(34.dp)) {
        val discAlpha = if (focused) 0.14f else 0.10f
        drawCircle(Palette.espresso.copy(alpha = discAlpha))

        val stroke = 2.4.dp.toPx()
        val inset = stroke / 2f + 1.dp.toPx()
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val tl = Offset(inset, inset)
        drawArc(Palette.espresso.copy(alpha = 0.18f), 0f, 360f, false, tl, arcSize, style = Stroke(stroke))
        if (indeterminate && spin != null) {
            drawArc(Palette.espresso, spin.value - 90f, 110f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        } else {
            val sweep = 360f * progress().coerceIn(0f, 1f)
            if (sweep > 1f) {
                drawArc(Palette.espresso, -90f, sweep, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        val sq = 10.dp.toPx()
        drawRoundRect(
            color = Palette.espresso,
            topLeft = Offset((size.width - sq) / 2f, (size.height - sq) / 2f),
            size = Size(sq, sq),
            cornerRadius = CornerRadius(2.5.dp.toPx()),
        )
    }
}

/** Smooth variable-sweep orbital arc loader (never a rigid linear 90° stick). */
@Composable
private fun OrbitalArcLoader(color: Color, trackColor: Color, size: Dp = 28.dp) {
    val inf = rememberInfiniteTransition(label = "orbital")
    val angle = inf.animateFloat(
        0f, 360f, infiniteRepeatable(tween(1050, easing = LinearEasing)), label = "rot",
    )
    val sweep = inf.animateFloat(
        48f, 148f, infiniteRepeatable(tween(780, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sw",
    )
    Canvas(Modifier.size(size)) {
        val stroke = 2.8.dp.toPx()
        val inset = stroke / 2f + 1.5.dp.toPx()
        val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
        val tl = Offset(inset, inset)
        drawArc(trackColor, 0f, 360f, false, tl, arcSize, style = Stroke(stroke))
        drawArc(color, angle.value - 90f, sweep.value, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** TVBee signature 4-point curated star spinning gently inside a twin Starlight Indigo orbital ring. */
@Composable
private fun StarlightVerifyIcon(size: Dp = 30.dp) {
    val inf = rememberInfiniteTransition(label = "verify")
    val rot = inf.animateFloat(
        0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "rot",
    )
    val breath = inf.animateFloat(
        0.84f, 1.08f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "br",
    )
    val starPath = remember {
        Path().apply {
            moveTo(0f, -7.5f)
            quadraticTo(1.8f, -1.8f, 7.5f, 0f)
            quadraticTo(1.8f, 1.8f, 0f, 7.5f)
            quadraticTo(-1.8f, 1.8f, -7.5f, 0f)
            quadraticTo(-1.8f, -1.8f, 0f, -7.5f)
            close()
        }
    }
    Canvas(Modifier.size(size)) {
        drawCircle(Palette.indigo.copy(alpha = 0.12f))
        val stroke = 2.2.dp.toPx()
        val inset = stroke / 2f + 1.dp.toPx()
        val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
        val tl = Offset(inset, inset)
        drawArc(Palette.indigo.copy(alpha = 0.65f), rot.value, 95f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(Palette.indigo.copy(alpha = 0.35f), rot.value + 180f, 95f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        val unitScale = (this.size.width / 30f) * breath.value
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        rotate(rot.value * 0.25f, c) {
            scale(unitScale, unitScale, c) {
                translate(c.x, c.y) {
                    drawPath(starPath, Palette.indigo)
                }
            }
        }
    }
}

/** Crisp vector clockwise refresh glyph for the failed/retry button state. */
@Composable
private fun RetryIcon(color: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val stroke = 2.6.dp.toPx()
        val inset = stroke / 2f + 2.dp.toPx()
        val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
        drawArc(
            color = color,
            startAngle = 25f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
        // Arrowhead at 315° (top-right, clockwise tangent points down-right)
        val r = arcSize.width / 2f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val ax = cx + r * 0.7071f
        val ay = cy - r * 0.7071f
        val head = 6.dp.toPx()
        drawLine(color, Offset(ax - head, ay), Offset(ax, ay), stroke, StrokeCap.Round)
        drawLine(color, Offset(ax, ay - head), Offset(ax, ay), stroke, StrokeCap.Round)
    }
}

// ------------------------------------------------------------------ cards

private val BannerScrim = Brush.horizontalGradient(
    0f to Color(0xD9040816),
    0.42f to Color(0x66040816),
    0.68f to Color.Transparent,
)

/** Featured hero card: 1050×392 (70% of the original 1500×560 design, per review). */
@Composable
fun FeaturedBanner(app: AppEntry, feature: Featured, onFocus: (Boolean) -> Unit, onClick: () -> Unit) {
    val fallbackBrush = remember(app.color, app.colorDark) {
        val c = parseColor(app.color)
        val d = parseColor(app.colorDark)
        Brush.linearGradient(listOf(d, c.copy(alpha = 0.9f).compositeOn(d)))
    }
    LiftCard(
        Modifier.width(1050.dp).height(392.dp), BannerShape, cornerRadius = 20.dp, focusedScale = 1.04f,
        onFocus = onFocus, onClick = onClick,
    ) {
        if (feature.hero != null) {
            val heroReq = rememberSizedRequest(imageUri(feature.hero), 1050, 392)
            AsyncImage(heroReq, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().background(fallbackBrush))
            val tileReq = rememberSizedRequest(app.tileUri, 420, 262)
            AsyncImage(
                tileReq, null,
                Modifier.align(Alignment.CenterEnd).padding(end = 90.dp).width(420.dp).height(262.dp)
                    .clip(BannerFallbackTileShape),
                contentScale = ContentScale.Crop,
            )
        }
        Box(Modifier.fillMaxSize().background(BannerScrim))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 45.dp, bottom = 40.dp).width(540.dp)) {
            if (feature.hero != null) {
                val badgeReq = rememberSizedRequest(app.tileUri, 84, 52)
                AsyncImage(badgeReq, null, Modifier.width(84.dp).height(52.dp).clip(BannerBadgeShape), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(17.dp))
            }
            Txt(feature.eyebrow, ts(18, 500, Color.White.copy(alpha = 0.72f)))
            Txt(app.name, ts(50, 600, Color.White, tracking = -0.02f), Modifier.padding(top = 4.dp), maxLines = 1)
            Txt(feature.headline, ts(21, 400, Color.White.copy(alpha = 0.86f), lineHeight = 30.sp()), Modifier.padding(top = 7.dp))
        }
    }
}

private fun Color.compositeOn(bg: Color): Color = Color(
    red = red * alpha + bg.red * (1 - alpha), green = green * alpha + bg.green * (1 - alpha),
    blue = blue * alpha + bg.blue * (1 - alpha), alpha = 1f,
)

private fun Int.sp() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

@Composable
fun CollectionCard(collection: Collection, apps: List<AppEntry>, onClick: () -> Unit) {
    val bgBrush = remember(collection.colors) { Brush.linearGradient(collection.colors.map { parseColor(it) }) }
    val fan = remember(apps) { apps.take(3) }
    LiftCard(Modifier.width(760.dp).height(428.dp), CollectionCardShape, cornerRadius = 22.dp, focusedScale = 1.09f, onClick = onClick) {
        Box(Modifier.fillMaxSize().background(bgBrush))
        Box(Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 52.dp).width(330.dp).height(230.dp)) {
            val spots = remember { listOf(Triple(0.dp, 40.dp, -8f), Triple(124.dp, 80.dp, 6f), Triple(56.dp, 0.dp, 0f)) }
            fan.reversed().forEachIndexed { i, a ->
                val (x, y, r) = spots[(i + (3 - fan.size)).coerceIn(0, 2)]
                AppTileArtwork(
                    a,
                    Modifier.offset(x, y).width(208.dp).height(130.dp).graphicsLayer {
                        rotationZ = r; shape = CollectionFanShape; clip = true
                    },
                    widthDp = 208,
                    heightDp = 130,
                )
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 44.dp)) {
            Txt(stringResource(R.string.collection_count, apps.size), ts(22, 500, Color.White.copy(alpha = 0.78f)))
            Txt(collection.title, ts(48, 600, Color.White, tracking = -0.01f), Modifier.padding(top = 8.dp))
            Txt(collection.subtitle, ts(24, 400, Color.White.copy(alpha = 0.84f)), Modifier.padding(top = 6.dp))
        }
    }
}

/** White card used for categories and "支持" items; turns solid white and lifts on focus. */
@Composable
fun SoftCard(modifier: Modifier, onClick: () -> Unit = {}, content: @Composable (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    LiftCard(
        modifier, SoftCardShape, cornerRadius = 22.dp, focusedScale = 1.09f,
        onFocus = { focused = it }, onClick = onClick,
    ) {
        // Opaque: a see-through fill let the card's own shadow show inside it (the "frame within a frame").
        Box(Modifier.fillMaxSize().background(if (focused) Palette.cardFocused else Palette.cardSolid)) { content(focused) }
    }
}

// ------------------------------------------------------------------ misc

@Composable
fun QrCode(text: String, size: Dp, modifier: Modifier = Modifier) {
    val bmp = remember(text) {
        val m = encodeQrMatrix(text)
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565)
        for (x in 0 until m.width) for (y in 0 until m.height) b.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        b.asImageBitmap()
    }
    // Integer pixels per module at every TV density, with any leftover space kept white.
    val side = with(LocalDensity.current) {
        val pixelsPerModule = (size.roundToPx() / bmp.width).coerceAtLeast(1)
        (bmp.width * pixelsPerModule).toDp()
    }
    Box(modifier.size(size).background(Color.White), contentAlignment = Alignment.Center) {
        Image(bmp, null, Modifier.size(side), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
    }
}

@Composable
fun timeAgo(iso: String): String {
    val t = runCatching { java.time.Instant.parse(iso) }.getOrNull() ?: return ""
    val days = java.time.Duration.between(t, java.time.Instant.now()).toDays()
    return when {
        days <= 0 -> stringResource(R.string.time_today)
        days == 1L -> stringResource(R.string.time_yesterday)
        days < 30 -> stringResource(R.string.time_days_ago, days)
        days < 60 -> stringResource(R.string.time_month_ago)
        days < 365 -> stringResource(R.string.time_months_ago, days / 30)
        days < 730 -> stringResource(R.string.time_year_ago)
        else -> stringResource(R.string.time_years_ago, days / 365)
    }
}

fun dateZh(iso: String): String {
    val t = runCatching { java.time.OffsetDateTime.parse(iso) }.getOrNull() ?: return ""
    val lang = AppLocale.activeLang
    return when (lang) {
        AppLang.EN -> t.format(DateTimeFormatter.ofPattern("MMM d, yyyy", lang.locale))
        AppLang.FR -> t.format(DateTimeFormatter.ofPattern("d MMM yyyy", lang.locale))
        AppLang.ES, AppLang.DE, AppLang.PT, AppLang.RU ->
            t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(lang.locale))
        AppLang.KO -> "${t.year}년 ${t.monthValue}월 ${t.dayOfMonth}일"
        AppLang.JA -> "${t.year}年${t.monthValue}月${t.dayOfMonth}日"
        AppLang.ZH_TW, AppLang.ZH_CN -> "${t.year} 年 ${t.monthValue} 月 ${t.dayOfMonth} 日"
    }
}

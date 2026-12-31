package com.xingxuan.tv.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.abs

sealed interface FocusFrameShape {
    data class RoundedRect(val cornerRadius: Dp) : FocusFrameShape
    data object Pill : FocusFrameShape
    data object Circle : FocusFrameShape
}

internal val LocalFocusFrame = staticCompositionLocalOf<FocusFrameController?> { null }
// null identifies the shared navigation bar, or the controls inside a separate Dialog window.
internal val LocalFramePage = staticCompositionLocalOf<Any?> { null }

internal fun FocusRequester.tryFocus(): Boolean =
    runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)

private const val FrameEpsilonPx = 0.5f

internal data class FrameBounds(val rect: Rect, val radius: Float) {
    fun maxDelta(other: Rect, otherRadius: Float): Float = maxOf(
        maxOf(abs(rect.left - other.left), abs(rect.top - other.top)),
        maxOf(abs(rect.right - other.right), abs(rect.bottom - other.bottom)),
        abs(radius - otherRadius),
    )

    fun inFlight(from: FrameBounds, to: FrameBounds, progress: Float): FrameBounds {
        if (progress == 1f) return this
        val weight = 1f - progress
        val a = from.rect
        val b = to.rect
        return FrameBounds(
            Rect(
                rect.left + (a.left - b.left) * weight, rect.top + (a.top - b.top) * weight,
                rect.right + (a.right - b.right) * weight, rect.bottom + (a.bottom - b.bottom) * weight,
            ),
            radius + (from.radius - to.radius) * weight,
        )
    }
}

/** Coordinates are taken INSIDE the lift and bounce layers, so both transforms (and ancestor
 * transforms such as the chart lift) are included exactly once. Only the owner measures a frame. */
internal class FrameTarget(
    val page: Any?,
    val requester: FocusRequester,
    private val shape: FocusFrameShape,
    private val density: Float,
    val behindContent: Boolean = false,
) {
    // Plain fields. An unfocused item only keeps the live handle for a later gain or recovery.
    var isFocused = false
    var coordinates: LayoutCoordinates? = null
    var bounds by mutableStateOf<FrameBounds?>(null)
        private set
    var visible by mutableStateOf(false)
        private set

    fun visibleRect(): Rect? = coordinates?.takeIf { it.isAttached }?.boundsInRoot()?.takeUnless { it.isEmpty }

    fun positioned(c: LayoutCoordinates) {
        if (coordinates !== c) coordinates = c
        if (isFocused) measure()
    }

    fun measure() {
        val c = coordinates?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 } ?: return
        val root = c.findRootCoordinates()
        val inView = !root.localBoundingBoxOf(c, clipBounds = true).isEmpty
        if (visible != inView) visible = inView
        // boundsInRoot clips at LazyRow/LazyColumn edges. Keep the full outline while entering the viewport.
        val rect = root.localBoundingBoxOf(c, clipBounds = false)
        if (rect.isEmpty) return
        val half = rect.minDimension / 2f
        val radius = when (shape) {
            is FocusFrameShape.RoundedRect -> shape.cornerRadius.value * density * rect.width / c.size.width
            FocusFrameShape.Pill, FocusFrameShape.Circle -> half
        }.coerceIn(0f, half)
        // Compare with the last published frame so slow subpixel travel still accumulates.
        val previous = bounds
        if (previous == null || previous.maxDelta(rect, radius) > FrameEpsilonPx) {
            bounds = FrameBounds(rect, radius)
        }
    }
}

/** One owner per window. Losing focus and disposing the old lazy item may happen after the new gain. */
internal class FocusFrameController {
    private val targets = mutableSetOf<FrameTarget>()
    var focused by mutableStateOf<FrameTarget?>(null)
        private set
    private var last: FrameTarget? = null
    var dialogs by mutableIntStateOf(0)

    fun hadFocusOn(page: Any?) = last != null && last?.page == page

    fun attach(target: FrameTarget) { targets.add(target) }

    fun detach(target: FrameTarget) {
        targets.remove(target)
        target.coordinates = null
        focus(target, false)
    }

    fun focus(target: FrameTarget, gained: Boolean) {
        if (gained) {
            focused?.isFocused = false
            target.isFocused = true
            target.measure()
            last = target
            focused = target
        } else if (focused === target) {
            target.isFocused = false
            focused = null
        }
    }

    /** Only run after a real gap in focus. Prefer the same slot, then the closest visible peer on
     * this page. Hidden kept-alive tabs and the controls underneath a dialog never participate. */
    fun recover(page: Any?, fallback: () -> Boolean): Boolean {
        val old = last?.takeIf { it.page == page }
        if (old == null && fallback()) return true
        val origin = old?.bounds?.rect?.center ?: Offset.Zero
        val candidates = targets.mapNotNull { target ->
            if (target.page != page) return@mapNotNull null
            val rect = target.visibleRect() ?: return@mapNotNull null
            target to (rect.center - origin).getDistanceSquared()
        }
        return candidates.sortedBy { it.second }.any { it.first.requester.tryFocus() } || fallback()
    }
}

/** A spring on the difference between two frames. A scroll, lift, resize or edge bounce changes
 * the live destination directly, never restarting the spring or filtering the scroll velocity. */
internal class FrameMotion {
    private var start: FrameBounds? = null
    private var end: FrameBounds? = null
    private var startBehindContent = false
    private var progress by mutableFloatStateOf(1f)
    var opacity by mutableFloatStateOf(0f)
        private set
    private var drawn: FrameBounds? = null

    var owner by mutableStateOf<FrameTarget?>(null)
        private set

    // Leave the bar on top and approach the numeral from behind, even on a mid-flight reversal.
    val behindContent: Boolean
        get() {
            val destination = owner?.behindContent == true
            return if (startBehindContent != destination && progress < 0.5f) startBehindContent else destination
        }

    fun clear() { owner = null; drawn = null; opacity = 0f }

    suspend fun move(target: FrameTarget) {
        // A focus event can precede first placement. Unsubscribe as soon as the bounds exist.
        val destination = target.bounds ?: snapshotFlow { target.bounds }.filterNotNull().first()
        startBehindContent = behindContent
        owner = target
        val from = drawn
        start = from
        end = destination
        if (from == null) {
            progress = 1f
            animate(0f, 1f, animationSpec = tween(145)) { value, _ -> opacity = value }
        } else {
            opacity = 1f
            val distance = from.maxDelta(destination.rect, destination.radius)
            if (distance <= FrameEpsilonPx) {
                progress = 1f
                return
            }
            progress = 0f
            // Keep the flight curve, but settle short moves at the same pixel tolerance as long ones.
            val flight = spring(dampingRatio = 0.87f, stiffness = 620f, visibilityThreshold = FrameEpsilonPx / distance)
            animate(0f, 1f, animationSpec = flight) { value, _ -> progress = value }
        }
    }

    fun sample(live: FrameBounds): FrameBounds {
        val from = start
        val to = end
        val frame = if (from == null || to == null) live else live.inFlight(from, to, progress)
        drawn = frame
        return frame
    }
}

/** Both drawing layers share one flight, focus observer and recovery loop per page/window. */
@Composable
internal fun rememberFocusFrameMotion(
    controller: FocusFrameController,
    page: Any? = null,
    allowBar: Boolean = false,
    scrolling: () -> Boolean = { false },
    fallback: () -> Boolean = { false },
): FrameMotion? {
    if (!LocalWindowInfo.current.isWindowFocused || controller.dialogs > 0) return null
    val motion = remember(controller, page) { FrameMotion() }
    val recover by rememberUpdatedState(fallback)
    val isScrolling by rememberUpdatedState(scrolling)
    fun current() = controller.focused?.takeIf { it.page == page || (allowBar && it.page == null) }

    LaunchedEffect(motion) {
        // A page or window may have finished a layer transform since its last placement.
        current()?.measure()
        snapshotFlow { current() }.collectLatest { target ->
            if (target?.bounds == null) {
                // A normal old-loss/new-gain pair can straddle a frame.
                withFrameNanos { }
                if (target?.bounds == null) motion.clear()
            }
            if (target != null) motion.move(target)
        }
    }
    LaunchedEffect(motion) {
        snapshotFlow { if (isScrolling()) true else current()?.visible }.collectLatest { visible ->
            if (visible == true) return@collectLatest
            // Never compete with Back scrolling to the tab bar, a page entry or horizontal bring-into-view.
            when {
                visible == false -> delay(360)
                !controller.hadFocusOn(page) -> delay(180)
                else -> withFrameNanos { }
            }
            repeat(4) {
                withFrameNanos { }
                if (current()?.visible == true || controller.recover(page, recover)) return@collectLatest
            }
        }
    }

    return motion
}

@Composable
internal fun FocusFrameLayer(
    motion: FrameMotion,
    modifier: Modifier,
    behindContent: Boolean = false,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val stroke = remember(density) { Stroke(with(density) { 5.dp.toPx() }) }
    val edgeStroke = remember(density) { Stroke(with(density) { 1.5.dp.toPx() }) }
    val shadowStroke = remember(density) { Stroke(with(density) { 4.dp.toPx() }) }
    val outset = stroke.width / 2f + with(density) { 1.5.dp.toPx() }
    // Both shadow bands start at the gold stroke's outer edge, leaving the gap clear.
    val outerEdge = outset + stroke.width / 2f
    val edgeOutset = outerEdge + edgeStroke.width / 2f
    val shadowOutset = outerEdge + shadowStroke.width / 2f
    val z = if (behindContent) -1f else 10f
    Canvas(modifier.zIndex(z).graphicsLayer().onGloballyPositioned { origin = it.positionInRoot() }) {
        val target = motion.owner ?: return@Canvas
        if (motion.behindContent != behindContent) return@Canvas
        val bounds = target.bounds ?: return@Canvas
        val alpha = motion.opacity
        if (alpha <= 0f) return@Canvas
        val frame = motion.sample(bounds)
        val rect = frame.rect
        if (rect.isEmpty) return@Canvas
        val radius = frame.radius.coerceIn(0f, rect.minDimension / 2f)
        val topLeft = rect.topLeft - origin
        fun drawRing(color: Color, offset: Float, style: Stroke, opacity: Float) {
            drawRoundRect(
                color, topLeft - Offset(offset, offset),
                Size(rect.width + 2f * offset, rect.height + 2f * offset), CornerRadius(radius + offset),
                alpha = opacity, style = style,
            )
        }
        val shadowColor = Color(0xFF693400)
        drawRing(shadowColor, shadowOutset, shadowStroke, alpha * 0.09f)
        drawRing(shadowColor, edgeOutset, edgeStroke, alpha * 0.22f)
        drawRing(Color(0xFFE88700), outset, stroke, alpha)
    }
}

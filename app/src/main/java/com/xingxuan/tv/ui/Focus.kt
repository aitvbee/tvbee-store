@file:OptIn(ExperimentalFoundationApi::class)

package com.xingxuan.tv.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun Key.isOk() = this == Key.DirectionCenter || this == Key.Enter || this == Key.NumPadEnter

/** Preserve the column where possible, including when the last row is incomplete. */
internal fun adjacentGridIndex(index: Int, step: Int, cols: Int, count: Int): Int? {
    val row = index / cols + step
    if (row < 0 || row * cols >= count) return null
    return minOf(row * cols + index % cols, count - 1)
}

/** Cancel geometric search only at actual row ends. Lazy rows can still compose off-screen neighbours.
 * The window's edgeBounceHost sees the original key before focus search and animates the unchanged target. */
fun Modifier.lockRowEdges(first: Boolean = false, last: Boolean = false): Modifier =
    if (!first && !last) this else focusProperties {
        if (first) left = FocusRequester.Cancel
        if (last) right = FocusRequester.Cancel
    }

/** Per tab page: the element that last had focus there, so coming back from a pushed screen lands on it exactly. */
class FocusMemory { var last: FocusRequester? = null }

/** Provided by kept-alive tab pages only; elsewhere null and nothing is recorded. */
val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

/**
 * Per-item elastic boundary bump state: zero overhead at rest, runs a crisp damped spring nudge
 * along X or Y purely inside [graphicsLayer] when a D-Pad key hits an edge.
 */
class EdgeBounceState(private val travelPx: Float) {
    private var displacement by mutableFloatStateOf(0f)
    val offset: Offset
        get() {
            val px = displacement
            return if (px == 0f) Offset.Zero else direction * px
        }
    private var job: Job? = null
    private var direction = Offset.Zero

    fun bump(scope: CoroutineScope, next: Offset) {
        if (next == Offset.Zero || (job?.isActive == true && direction == next)) return
        reset()
        direction = next
        job = scope.launch {
            animate(0f, travelPx, animationSpec = tween(70, easing = FastOutSlowInEasing)) { px, _ -> displacement = px }
            animate(travelPx, 0f, animationSpec = spring(dampingRatio = 0.42f, stiffness = 850f, visibilityThreshold = 0.25f)) { px, _ ->
                displacement = px.coerceIn(-travelPx, travelPx)
            }
            displacement = 0f
        }
    }

    fun reset() {
        job?.cancel()
        job = null
        displacement = 0f
    }
}

@Composable
fun rememberEdgeBounce(travel: Dp = 10.dp): EdgeBounceState {
    val travelPx = with(LocalDensity.current) { travel.toPx() }
    return remember(travelPx) { EdgeBounceState(travelPx) }
}

/**
 * Global coordinator for focus edge-bounce feedback across all screens and dialogs.
 * Tracks whichever focusable element currently holds focus; when a directional D-Pad KeyDown
 * finishes without moving focus (e.g. shelf start/end, top bar Up, grid boundary, dialog edge),
 * triggers a subtle spring nudge on that focused element.
 */
class EdgeBounceController(private val scope: CoroutineScope) {
    var focused: EdgeBounceState? = null
        private set
    private var suppressUntilMs: Long = 0L
    private var checkJob: Job? = null
    private var pendingDirection = Offset.Zero
    private var lastDirection: Key? = null
    private var lastDown = 0L

    // Some remotes send a fresh press for every repeat. Coalesce only bursts in the same direction.
    fun acceptDirection(key: Key, time: Long, repeated: Boolean): Boolean {
        val interval = if (repeated) 85L else 32L
        if (key == lastDirection && time - lastDown in 0 until interval) return false
        lastDirection = key
        lastDown = time
        return true
    }

    fun onFocus(state: EdgeBounceState, isFocused: Boolean) {
        if (isFocused) {
            if (focused !== state) focused?.reset()
            focused = state
            pendingDirection = Offset.Zero
        } else if (focused === state) {
            focused = null
            pendingDirection = Offset.Zero
            state.reset()
        }
    }

    fun suppress(durationMs: Long = 180L) {
        val until = SystemClock.uptimeMillis() + durationMs
        if (until > suppressUntilMs) suppressUntilMs = until
    }

    fun onDirectionKeyDown(direction: Offset) {
        // Down can hand focus to a newly composed page asynchronously. Horizontal row edges
        // are synchronous, even immediately after a tab change.
        fun suppressed(d: Offset) = d.y != 0f && SystemClock.uptimeMillis() < suppressUntilMs
        // A focus change clears the pending direction. Only the last key in a frame needs checking.
        pendingDirection = if (focused == null || suppressed(direction)) Offset.Zero else direction
        if (pendingDirection == Offset.Zero || checkJob?.isActive == true) return
        checkJob = scope.launch {
            withFrameNanos { }
            val next = pendingDirection
            pendingDirection = Offset.Zero
            if (next != Offset.Zero && !suppressed(next)) focused?.bump(scope, next)
        }
    }
}

val LocalEdgeBounce = staticCompositionLocalOf<EdgeBounceController?> { null }

/** Observe the foreground only. The window and its full-size background never translate. */
internal fun Modifier.edgeBounceHost(controller: EdgeBounceController, frame: FocusFrameController): Modifier =
    onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val direction = when (e.key) {
            Key.DirectionLeft -> Offset(-1f, 0f)
            Key.DirectionRight -> Offset(1f, 0f)
            Key.DirectionUp -> Offset(0f, -1f)
            Key.DirectionDown -> Offset(0f, 1f)
            else -> return@onPreviewKeyEvent false
        }
        val event = e.nativeKeyEvent
        if (frame.focused?.visible == false ||
            !controller.acceptDirection(e.key, event.eventTime, event.repeatCount > 0)
        ) return@onPreviewKeyEvent true
        if (event.repeatCount == 0) controller.onDirectionKeyDown(direction)
        false
    }

private class KeyPress {
    var down = false
    var longFired = false
}

/**
 * Focusable + OK-to-click + long-press-OK, the TV way. Clicks fire on key-up so a long press
 * (key auto-repeat) can be told apart from a click.
 * Pass [edgeBounce] if the caller already owns a [graphicsLayer] (e.g. [LiftCardCore]) so translation
 * applies to the entire clipped layer; otherwise [tvClickable] applies its own edge-bounce layer.
 */
@Composable
fun Modifier.tvClickable(
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    edgeBounce: EdgeBounceState? = null,
    frameShape: FocusFrameShape = FocusFrameShape.Pill,
    scale: (() -> Float)? = null,
    behindContent: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val press = remember { KeyPress() }
    val memory = LocalFocusMemory.current
    val req = remember { FocusRequester() }
    val frame = LocalFocusFrame.current
    val page = LocalFramePage.current
    val density = LocalDensity.current.density
    val target = remember(page, frameShape, density, behindContent) {
        FrameTarget(page, req, frameShape, density, behindContent)
    }
    val controller = LocalEdgeBounce.current
    val ownBounce = if (edgeBounce == null && controller != null) rememberEdgeBounce(travel = 8.dp) else null
    val bounce = edgeBounce ?: ownBounce
    DisposableEffect(controller, bounce, frame, target) {
        frame?.attach(target)
        onDispose {
            frame?.detach(target)
            if (bounce != null) controller?.onFocus(bounce, false)
        }
    }
    return this
        .then(
            if (ownBounce != null || scale != null) {
                Modifier.graphicsLayer {
                    val s = scale?.invoke() ?: 1f
                    scaleX = s
                    scaleY = s
                    if (ownBounce != null) {
                        // Match the previous outer scale applied to the inner translation.
                        val offset = ownBounce.offset
                        translationX = offset.x * s
                        translationY = offset.y * s
                    }
                }
            } else Modifier,
        )
        .onGloballyPositioned { target.positioned(it) }
        .onFocusChanged {
            frame?.focus(target, it.isFocused)
            if (!it.isFocused) { press.down = false; press.longFired = false }
            if (it.isFocused && memory != null) memory.last = req
            if (bounce != null) controller?.onFocus(bounce, it.isFocused)
            onFocus(it.isFocused)
        }
        .onKeyEvent { e ->
            if (!e.key.isOk()) return@onKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> {
                    press.down = true
                    if (e.nativeKeyEvent.repeatCount >= 1 && onLongClick != null && !press.longFired && enabled) {
                        press.longFired = true
                        onLongClick()
                    }
                    true
                }
                KeyEventType.KeyUp -> {
                    val fire = press.down && !press.longFired && enabled
                    press.down = false
                    press.longFired = false
                    if (fire) onClick()
                    true
                }
                else -> false
            }
        }
        .focusRequester(req)
        .focusable(enabled)
}

/**
 * The tvOS "lift": scale up and draw a crisp luminous focus rim on focus.
 * Avoids real-time RenderNode shadowElevation tessellation (which causes HWUI draw-command stalls
 * on TV GPUs when animating focus or scrolling shelves) and eliminates the extra glare child Box.
 * [progress] can be read by callers (e.g. AppTile label slide) so each card runs only ONE animation.
 */
@Composable
fun LiftCard(
    modifier: Modifier = Modifier,
    shape: Shape,
    cornerRadius: Dp = 16.dp,
    focusedScale: Float = 1.13f,
    @Suppress("UNUSED_PARAMETER") restElevation: Dp = 0.dp,
    @Suppress("UNUSED_PARAMETER") focusElevation: Dp = 0.dp,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") glare: Boolean = false,
    behindContent: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "lift")
    LiftCardCore(
        modifier = modifier,
        shape = shape,
        cornerRadius = cornerRadius,
        focusedScale = focusedScale,
        behindContent = behindContent,
        progress = { p.value },
        focused = focused,
        onFocusChange = { focused = it; onFocus(it) },
        onLongClick = onLongClick,
        onClick = onClick,
        content = content,
    )
}

@Composable
internal fun LiftCardCore(
    modifier: Modifier,
    shape: Shape,
    cornerRadius: Dp,
    focusedScale: Float,
    progress: () -> Float,
    focused: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
    behindContent: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val bounce = rememberEdgeBounce(travel = 10.dp)
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val t = progress()
                val s = 1f + (focusedScale - 1f) * t
                scaleX = s; scaleY = s
                val offset = bounce.offset
                translationX = offset.x
                translationY = offset.y
                this.shape = shape
                clip = true
            }
            .tvClickable(
                onFocus = onFocusChange, onLongClick = onLongClick, edgeBounce = bounce,
                frameShape = FocusFrameShape.RoundedRect(cornerRadius), behindContent = behindContent,
                onClick = onClick,
            ),
    ) {
        content(focused)
    }
}

/** Rows: keep the focused item inside the safe margins (the tvOS rows never let a tile touch the edge). */
class RowBringIntoView(private val padPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val start = offset - padPx
        val end = offset + size - (containerSize - padPx)
        return when {
            start < 0 -> start
            end > 0 -> end
            else -> 0f
        }
    }
}

/** Carousels: always centre the focused banner. */
object CenterBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - (containerSize - size) / 2f
}

/** Pages: park the focused row at a fixed line, so the shelf title above it stays readable. */
class PivotBringIntoView(private val pivot: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - containerSize * pivot
}

/**
 * Long reading pages (detail): scroll only as much as needed to keep the focused element clear of the edges.
 * Near the top this alone would strand the page part-way, so [PageScroller] snaps to the very top whenever
 * the focused element would still be in view there.
 */
class KeepVisibleBringIntoView(private val topPx: Float, val bottomPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val start = offset - topPx
        val end = offset + size - (containerSize - bottomPx)
        return when {
            start < 0 -> start
            end > 0 -> minOf(end, start)
            else -> 0f
        }
    }
}

/**
 * Scrolls a page (a LazyColumn or ScrollState) to keep the focused element at the place its [BringIntoViewSpec]
 * asks for, using a single continuous critically-damped spring loop.
 * Unlike cancelling & restarting Animatable.animateTo (which resets velocity to 0 on every rapid D-pad press
 * and causes stop-start stutter), re-targeting simply updates [remaining] while keeping full velocity.
 */
class PageScroller(
    private val scrollable: ScrollableState,
    private val scope: CoroutineScope,
    private val distanceToTop: () -> Float,
) {
    constructor(state: LazyListState, scope: CoroutineScope) : this(
        scrollable = state,
        scope = scope,
        distanceToTop = {
            if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat() else Float.NaN
        },
    )

    constructor(state: ScrollState, scope: CoroutineScope) : this(
        scrollable = state,
        scope = scope,
        distanceToTop = { state.value.toFloat() },
    )

    var spec: BringIntoViewSpec = PivotBringIntoView(0.3f)
    var viewport: LayoutCoordinates? = null
    private var scrollJob: Job? = null
    private var remaining = 0f
    private var velocity = 0f

    fun stop() {
        scrollJob?.cancel()
        scrollJob = null
        remaining = 0f
        velocity = 0f
    }

    /**
     * [firstItem]: the first item's own coordinates when the request comes from inside it. It is laid out even when
     * it has scrolled off screen (focus coming back up composes it), so the whole way to the top is known then too.
     */
    fun request(child: LayoutCoordinates, rect: Rect, firstItem: LayoutCoordinates? = null) {
        val vp = viewport ?: return
        if (!vp.isAttached || !child.isAttached) return
        val top = vp.localPositionOf(child, rect.topLeft).y
        val h = vp.size.height.toFloat()
        val keep = spec as? KeepVisibleBringIntoView
        val toTop = when {
            keep == null -> Float.NaN
            scrollable is LazyListState && firstItem != null && firstItem.isAttached ->
                scrollable.layoutInfo.beforeContentPadding - vp.localPositionOf(firstItem, Offset.Zero).y
            else -> distanceToTop()
        }
        val d = if (keep != null && !toTop.isNaN() && top + toTop + rect.height <= h - keep.bottomPx) {
            -toTop
        } else {
            spec.calculateScrollDistance(top, rect.height, h)
        }
        // A new request supersedes the entire old destination, including its residual velocity.
        // Reversing direction or landing at the pivot must never coast past the focused row.
        if (abs(d) < 0.5f) {
            stop()
            return
        }
        if (scrollJob?.isActive != true || velocity * d < 0f) velocity = 0f
        remaining = d
        if (scrollJob?.isActive == true) return
        scrollJob = scope.launch {
            scrollable.scroll {
                var lastNanos = 0L
                val omega = 16f // critically-damped natural frequency (~0.28s silky settle, zero overshoot)
                while (abs(remaining) >= 0.5f) {
                    val dt = withFrameNanos { now ->
                        val step = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1e9f).coerceIn(0.001f, 0.05f)
                        lastNanos = now
                        step
                    }
                    if (abs(remaining) <= 1f) {
                        scrollBy(remaining)
                        break
                    }
                    val x = -remaining
                    val decay = exp(-omega * dt)
                    val c1 = x
                    val c2 = velocity + omega * x
                    val nextX = (c1 + c2 * dt) * decay
                    val nextV = (c2 - omega * (c1 + c2 * dt)) * decay
                    val delta = (nextX - x).coerceIn(minOf(0f, remaining), maxOf(0f, remaining))
                    val consumed = scrollBy(delta)
                    // At a hard edge even a subpixel request can go unconsumed forever.
                    if (consumed == 0f || (abs(delta) > 0.5f && abs(consumed) < 0.1f)) break
                    remaining -= consumed
                    velocity = nextV
                }
                remaining = 0f
                velocity = 0f
            }
        }
    }
}

class PageScrollElement(private val scroller: PageScroller, private val first: Boolean = false) : ModifierNodeElement<PageScrollNode>() {
    override fun create() = PageScrollNode(scroller, first)
    override fun update(node: PageScrollNode) { node.scroller = scroller; node.first = first }
    override fun equals(other: Any?) = other is PageScrollElement && other.scroller === scroller && other.first == first
    override fun hashCode() = System.identityHashCode(scroller) * 31 + first.hashCode()
}

/** [first]: wraps the page's first item, so a request from inside it knows where the top of the page is. */
class PageScrollNode(var scroller: PageScroller, var first: Boolean) : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val rect = boundsProvider() ?: Rect(Offset.Zero, childCoordinates.size.toSize())
        scroller.request(childCoordinates, rect, if (first) requireLayoutCoordinates() else null)
        // Not forwarded: the LazyColumn must not run its own (fast) scroll for the same request.
    }
}

/** Wraps each item of a page so its focus requests go through [PageScrollNode]. */
class PageListScope(
    private val base: LazyListScope, private val itemModifier: Modifier, private val firstItemModifier: Modifier,
    val list: LazyListState, val pageScope: CoroutineScope,
) : LazyListScope {
    var itemCount = 0
        private set

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val m = if (itemCount++ == 0) firstItemModifier else itemModifier
        base.item(key, contentType) { val scope = this; Box(m) { scope.content() } }
    }

    override fun items(
        count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val startsPage = itemCount == 0
        itemCount += count
        val m = itemModifier
        val f = firstItemModifier
        base.items(count, key, contentType) { i -> val scope = this; Box(if (startsPage && i == 0) f else m) { scope.itemContent(i) } }
    }
}

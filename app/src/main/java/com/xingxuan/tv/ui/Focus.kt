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
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun Key.isOk() = this == Key.DirectionCenter || this == Key.Enter || this == Key.NumPadEnter

/** Per tab page: the element that last had focus there, so coming back from a pushed screen lands on it exactly. */
class FocusMemory { var last: FocusRequester? = null }

/** Provided by kept-alive tab pages only; elsewhere null and nothing is recorded. */
val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

private class KeyPress {
    var down = false
    var longFired = false
}

/**
 * Focusable + OK-to-click + long-press-OK, the TV way. Clicks fire on key-up so a long press
 * (key auto-repeat) can be told apart from a click.
 */
@Composable
fun Modifier.tvClickable(
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val press = remember { KeyPress() }
    val memory = LocalFocusMemory.current
    val req = if (memory != null) remember { FocusRequester() } else null
    return this
        .onFocusChanged {
            if (!it.isFocused) { press.down = false; press.longFired = false }
            if (it.isFocused && memory != null) memory.last = req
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
        .then(if (req != null) Modifier.focusRequester(req) else Modifier)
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
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "lift")
    LiftCardCore(
        modifier = modifier,
        shape = shape,
        cornerRadius = cornerRadius,
        focusedScale = focusedScale,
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
    @Suppress("UNUSED_PARAMETER") cornerRadius: Dp,
    focusedScale: Float,
    progress: () -> Float,
    focused: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val t = progress()
                val s = 1f + (focusedScale - 1f) * t
                scaleX = s; scaleY = s
                this.shape = shape
                clip = true
            }
            .tvClickable(onFocus = onFocusChange, onLongClick = onLongClick, onClick = onClick),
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
            scrollable is LazyListState && firstItem != null && firstItem.isAttached ->
                scrollable.layoutInfo.beforeContentPadding - vp.localPositionOf(firstItem, Offset.Zero).y
            else -> distanceToTop()
        }
        val d = if (keep != null && !toTop.isNaN() && top + toTop + rect.height <= h - keep.bottomPx) {
            -toTop
        } else {
            spec.calculateScrollDistance(top, rect.height, h)
        }
        if (abs(d) < 0.5f) return
        remaining = d
        if (scrollJob?.isActive == true) return
        scrollJob = scope.launch {
            scrollable.scroll {
                var lastNanos = 0L
                val omega = 16f // critically-damped natural frequency (~0.28s silky settle, zero overshoot)
                while (abs(remaining) > 0.5f || abs(velocity) > 8f) {
                    val dt = withFrameNanos { now ->
                        val step = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1e9f).coerceIn(0.001f, 0.05f)
                        lastNanos = now
                        step
                    }
                    val x = -remaining
                    val decay = exp(-omega * dt)
                    val c1 = x
                    val c2 = velocity + omega * x
                    val nextX = (c1 + c2 * dt) * decay
                    val nextV = (c2 - omega * (c1 + c2 * dt)) * decay
                    val delta = nextX - x
                    val consumed = scrollBy(delta)
                    remaining -= consumed
                    velocity = nextV
                    if (abs(delta) > 0.5f && abs(consumed) < 0.1f) {
                        remaining = 0f
                        velocity = 0f
                        break
                    }
                }
                if (abs(remaining) in 0.5f..2f) scrollBy(remaining)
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
) : LazyListScope {
    private var count = 0

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val m = if (count++ == 0) firstItemModifier else itemModifier
        base.item(key, contentType) { val scope = this; Box(m) { scope.content() } }
    }

    override fun items(
        count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val startsPage = this.count == 0
        this.count += count
        val m = itemModifier
        val f = firstItemModifier
        base.items(count, key, contentType) { i -> val scope = this; Box(if (startsPage && i == 0) f else m) { scope.itemContent(i) } }
    }
}

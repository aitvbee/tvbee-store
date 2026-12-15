@file:OptIn(ExperimentalFoundationApi::class)

package com.xingxuan.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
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
 * The tvOS "lift": scale up, deepen the shadow and light the top edge when focused.
 * [content] gets the animated focus state.
 */
@Composable
fun LiftCard(
    modifier: Modifier = Modifier,
    shape: Shape,
    focusedScale: Float = 1.1f,
    restElevation: Dp = 5.dp,
    focusElevation: Dp = 26.dp,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    glare: Boolean = true,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // One 0→1 progress drives scale, shadow and glare. It is only read inside the layer / draw blocks,
    // so the 340 ms lift runs on the render side without recomposing or re-measuring the card.
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "lift")
    val rest = if (Perf.lite) 0.dp else restElevation
    Box(
        modifier
            .graphicsLayer {
                val t = p.value
                val s = 1f + (focusedScale - 1f) * t
                scaleX = s; scaleY = s
                shadowElevation = (rest + (focusElevation - rest) * t).toPx()
                this.shape = shape
                clip = true
                ambientShadowColor = Color.Black
                spotShadowColor = Color.Black
            }
            .tvClickable(onFocus = { focused = it; onFocus(it) }, onLongClick = onLongClick, onClick = onClick),
    ) {
        content(focused)
        if (glare && !Perf.lite) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val b = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.32f), 0.6f to Color.Transparent,
                            center = Offset(size.width * 0.3f, -size.height * 0.25f), radius = size.width * 0.95f,
                        )
                        onDrawBehind { val a = p.value; if (a > 0.01f) drawRect(b, alpha = a) }
                    },
            )
        }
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

/**
 * Vertical page moves, tvOS style: a critically damped, soft spring — eases in, glides, settles without
 * overshoot (~0.43 s to 95 %, ~0.6 s to rest). Compose's lazy lists always use their own stiff spring
 * (~0.15 s), so pages run this one through [PageScroller] instead.
 */
val PageScrollSpec: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 120f)

/** Pages: park the focused row at a fixed line, so the shelf title above it stays readable. */
class PivotBringIntoView(private val pivot: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - containerSize * pivot
}

/**
 * Long reading pages (detail): scroll only as much as needed to keep the focused element clear of the edges.
 * Near the top this alone would strand the page part-way (coming back up, the button deep in the header is
 * already "visible" long before the artwork above it is), so [PageScroller] snaps to the very top whenever
 * the focused element would still be in view there — the page returns to exactly where it opened.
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
 * Scrolls a page (a LazyColumn) to keep the focused element at the place its [BringIntoViewSpec] asks for,
 * with [PageScrollSpec]. Every page item is wrapped in [PageScrollElement], which catches the focus
 * "bring into view" requests before they reach the LazyColumn (whose built-in animation can't be changed).
 * A new request while still gliding re-targets the same animation and keeps its velocity.
 */
class PageScroller(private val state: LazyListState, private val scope: CoroutineScope) {
    var spec: BringIntoViewSpec = PivotBringIntoView(0.3f)
    var viewport: LayoutCoordinates? = null
    private val anim = Animatable(0f)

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
        // The distance back to the top: known from the first item's position when the request comes from inside it
        // (it may be entirely off screen — keys pressed quickly bring focus back before the page has caught up),
        // otherwise only while the first item is still on screen.
        val toTop = when {
            firstItem != null && firstItem.isAttached ->
                state.layoutInfo.beforeContentPadding - vp.localPositionOf(firstItem, Offset.Zero).y
            state.firstVisibleItemIndex == 0 -> state.firstVisibleItemScrollOffset.toFloat()
            else -> Float.NaN
        }
        val d = if (keep != null && !toTop.isNaN() && top + toTop + rect.height <= h - keep.bottomPx) {
            -toTop
        } else {
            spec.calculateScrollDistance(top, rect.height, h)
        }
        if (abs(d) < 0.5f) return
        val target = anim.value + d
        scope.launch {
            // A newer scroll on the same state cancels this one; the Animatable keeps value and velocity.
            state.scroll {
                var last = anim.value
                anim.animateTo(target, PageScrollSpec, anim.velocity) {
                    scrollBy(value - last)
                    last = value
                }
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

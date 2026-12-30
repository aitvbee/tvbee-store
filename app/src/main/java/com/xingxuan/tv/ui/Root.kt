package com.xingxuan.tv.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.CompositingStrategy
import android.os.SystemClock
import androidx.compose.runtime.withFrameNanos
import com.xingxuan.tv.ghcp.HomeLink
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xingxuan.tv.R
import com.xingxuan.tv.XingXuanApp
import com.xingxuan.tv.data.Analytics
import com.xingxuan.tv.data.AppDownloadStats
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.install.InstallEvent
import com.xingxuan.tv.install.InstallManager
import com.xingxuan.tv.install.InstallState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

enum class Tab(@StringRes val labelRes: Int) {
    GitHub(R.string.tab_github),
    Home(R.string.tab_home),
    Charts(R.string.tab_charts),
    Video(R.string.tab_video),
    Games(R.string.tab_games),
    Tools(R.string.tab_tools),
    Family(R.string.tab_family),
    Search(R.string.tab_search),
}

sealed interface Route {
    data class Detail(val appId: String) : Route
    data class CollectionList(val id: String) : Route
    data class CategoryList(val category: String) : Route
    data class Charts(val initialMode: Int = 0) : Route
    data object Installed : Route
}

/** Everything a screen needs to navigate and act; one instance per Root. */
class Nav(
    val catalog: () -> Catalog,
    val states: () -> Map<String, InstallState>,
    val installs: InstallManager,
    val analytics: Analytics,
    val open: (Route) -> Unit,
    val selectTab: (Tab) -> Unit,
    val menu: (AppEntry) -> Unit,
    val showQr: (title: String, url: String) -> Unit,
    val toast: (String) -> Unit,
    val startActivity: (Intent) -> Unit,
    /** A tile got focus: warm its detail artwork once focus has rested there a moment. */
    val prefetch: (AppEntry) -> Unit = {},
    /** Opens the 星选 TV update sheet (when an update is known). */
    val showUpdate: () -> Unit = {},
) {
    fun openApp(app: AppEntry, from: String) {
        returnFocus = from
        analytics.rememberSlot(app.id, from)
        if (from.startsWith("featured/")) {
            analytics.event("hero_click", mapOf("app_id" to app.id, "source_slot" to "hero"))
        }
        open(Route.Detail(app.id))
    }

    /** Key of the tile that opened the current screen; that tile takes focus back when we return. */
    var returnFocus: String? = null

    /** What the primary button does for an app in a given state. */
    fun primary(app: AppEntry) {
        when (val s = states()[app.id]) {
            is InstallState.Installed -> if (s.update) {
                installs.install(app)
            } else {
                installs.launchIntent(app)?.let {
                    analytics.event("app_launch", mapOf("app_id" to app.id, "source_slot" to analytics.slotOf(app.id)))
                    startActivity(it)
                }
            }
            is InstallState.Downloading -> installs.cancel(app)
            is InstallState.Incompatible, InstallState.Verifying, InstallState.Installing -> Unit
            else -> installs.install(app)
        }
    }

    fun uninstall(app: AppEntry) {
        installs.uninstallIntent(app)?.let {
            analytics.event("app_uninstall", mapOf("app_id" to app.id))
            startActivity(it)
        }
    }
}

val LocalNav = compositionLocalOf<Nav> { error("no Nav") }

/** Aggregated per-app download counters from TVBee Store Stats (served via CDN counts.json + local optimistic bumps). */
val LocalStats = compositionLocalOf<Map<String, AppDownloadStats>> { emptyMap() }

/** The element a screen wants focused when focus enters it from outside (tab bar, first show). */
val LocalEntryFocus = compositionLocalOf { FocusRequester() }

@Composable
fun Root(app: XingXuanApp, initialSplash: Boolean = false) {
    val catalog by app.catalog.catalog.collectAsState()
    val states by app.installs.states.collectAsState()
    val stats by app.stats.counts.collectAsState()
    val selfUpdate by app.self.entry.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var splashVisible by remember { mutableStateOf(initialSplash) }

    // `tab` is the page on screen; `pendingTab` is the tab under focus. Focus moves only touch `pendingTab`
    // (read inside the tab bar alone), so the highlight reacts at once and Root doesn't recompose per tab;
    // the page follows once focus rests (or immediately on OK / Down).
    var tab by remember { mutableStateOf(Tab.Home) }
    val pendingTab = remember { mutableStateOf(Tab.Home) }
    val stack = remember { mutableStateListOf<Route>() }
    val lastDepth = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    var qr by remember { mutableStateOf<Pair<String, String>?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var permissionPrompt by remember { mutableStateOf<InstallEvent.NeedsUnknownSourcesPermission?>(null) }
    var storagePermissionAppId by remember { mutableStateOf<String?>(null) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val appId = storagePermissionAppId
        storagePermissionAppId = null
        if (appId != null) app.installs.onStoragePermissionResult(appId, granted)
    }
    var updateOpen by remember { mutableStateOf(false) }
    var exitOpen by remember { mutableStateOf(false) }

    @OptIn(ExperimentalFoundationApi::class)
    val lists = remember { Tab.entries.associateWith { LazyListState(prefetchStrategy = LazyListPrefetchStrategy(nestedPrefetchItemCount = 2)) } }
    val homeScroll = rememberScrollState()
    val tabFocus = remember { Tab.entries.associateWith { FocusRequester() } }
    var tabBarFocused by remember { mutableStateOf(false) }
    // One pair per page: while two pages cross-fade, each keeps its own requesters, so focus can't land in the outgoing one.
    val contentFocus = remember { Tab.entries.associateWith { FocusRequester() } }
    val entryFocus = remember { Tab.entries.associateWith { FocusRequester() } }
    val focusMemory = remember { Tab.entries.associateWith { FocusMemory() } }
    val routeEntry = remember { FocusRequester() }

    // Tab pages are built once and then kept: switching only animates layers. `alive` is the build order.
    val alive = remember { mutableStateListOf(Tab.Home) }
    var dir by remember { mutableIntStateOf(1) }
    var warming by remember { mutableStateOf<Tab?>(null) }
    var onScreen by remember { mutableStateOf(Tab.Home) }
    val go: (Tab) -> Unit = { t ->
        if (t != tab) {
            val n = Tab.entries.size
            val diff = t.ordinal - tab.ordinal
            dir = when {
                diff == -(n - 1) -> 1   // wrapped right: Search -> GitHub
                diff == (n - 1) -> -1   // wrapped left: GitHub -> Search
                diff > 0 -> 1
                else -> -1
            }
            if (t !in alive) alive.add(t)
            tab = t
        }
    }
    val showTab: (Tab) -> Unit = { t -> pendingTab.value = t; go(t) }
    val focusPage: (Tab) -> Boolean = { t -> entryFocus.getValue(t).tryFocus() || contentFocus.getValue(t).tryFocus() }

    val cannotOpenMsg = stringResource(R.string.toast_cannot_open)
    val start: (Intent) -> Unit = { i ->
        try {
            context.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            toast = cannotOpenMsg
        } catch (_: SecurityException) {
            toast = cannotOpenMsg
        }
    }
    val prefetchJob = remember { arrayOfNulls<Job>(1) }
    val nav = remember {
        Nav(
            catalog = { app.catalog.catalog.value }, states = { app.installs.states.value }, installs = app.installs,
            analytics = app.analytics,
            open = { stack.add(it) },
            selectTab = { t ->
                stack.clear()
                showTab(t)
                scope.launch {
                    withFrameNanos { }; withFrameNanos { }
                    focusPage(t)
                }
            },
            menu = { menuFor = it }, showQr = { t, u -> qr = t to u },
            toast = { toast = it }, startActivity = start, showUpdate = { updateOpen = true },
            prefetch = { a ->
                // Only for the tile focus rests on: sweeping along a shelf starts nothing.
                prefetchJob[0]?.cancel()
                prefetchJob[0] = scope.launch { delay(PREFETCH_DWELL_MS); prefetchDetail(context, app.catalog.catalog.value, a) }
            },
        )
    }

    LaunchedEffect(Unit) {
        app.installs.events.collect { e ->
            when (e) {
                is InstallEvent.Message -> toast = e.text
                is InstallEvent.NeedsUnknownSourcesPermission -> permissionPrompt = e
                is InstallEvent.NeedsStoragePermission -> {
                    storagePermissionAppId = e.appId
                    runCatching { storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
                        .onFailure {
                            storagePermissionAppId = null
                            app.installs.onStoragePermissionResult(e.appId, false)
                        }
                }
            }
        }
    }
    // Fade through: only one page is ever drawn. The page on screen fades out while drifting away, and only then
    // does the new one fade in, gliding in from the side you moved towards. Pages never overlap, so nothing can
    // show through anything (no ghosting, no off-screen buffers). A change of mind mid-way carries on from the
    // current alpha / offset instead of jumping.
    val pageAlpha = remember { Animatable(1f) }
    val pageShift = remember { Animatable(0f) } // fraction of the page width
    LaunchedEffect(tab) {
        val t = tab
        if (onScreen != t) {
            if (pageAlpha.value > 0f) coroutineScope {
                launch { pageShift.animateTo(if (Perf.lite) 0f else -dir * EXIT_SHIFT, PageOut) }
                pageAlpha.animateTo(0f, PageOut)
            }
            onScreen = t
            pageShift.snapTo(if (Perf.lite) 0f else dir * ENTER_SHIFT)
        }
        coroutineScope {
            launch { pageShift.animateTo(0f, PageGlideIn) }
            pageAlpha.animateTo(1f, PageFadeIn)
        }
    }
    val covered = stack.isNotEmpty()
    val top = stack.lastOrNull()
    // One screen_view per page actually shown: the tab layer when nothing is pushed, else the top screen.
    LaunchedEffect(tab, top) {
        when (val r = top) {
            null -> {
                val tName = tab.name.lowercase()
                app.analytics.screen(tName)
                app.analytics.event("tab_view", mapOf("tab" to tName))
            }
            is Route.Detail -> {
                app.analytics.screen("detail", mapOf("app_id" to r.appId))
                app.analytics.event(
                    "detail_view",
                    mapOf("app_id" to r.appId, "source_slot" to app.analytics.slotOf(r.appId)),
                )
            }
            is Route.CollectionList -> app.analytics.screen("collection", mapOf("collection_id" to r.id))
            is Route.CategoryList -> app.analytics.screen("category", mapOf("category" to r.category))
            is Route.Charts -> app.analytics.screen("charts", mapOf("mode" to r.initialMode))
            Route.Installed -> app.analytics.screen("installed")
        }
    }
    // A screen pushed straight from the tab layer zooms and fades in over it, on its own opaque background, while the
    // layer stays fully drawn underneath and eases back (no dip to the background); deeper pushes and all pops switch
    // at once.
    val routeIn = remember(top) { Animatable(if (top != null && stack.size == 1 && lastDepth.intValue == 0) 0f else 1f) }
    LaunchedEffect(routeIn) {
        if (routeIn.value < 1f) {
            // Building a detail page takes a few long frames on a TV box; start the clock only once it has been laid
            // out and drawn, or most of the animation passes before its first visible frame.
            repeat(3) { withFrameNanos { } }
        }
        routeIn.animateTo(1f, tween(if (Perf.lite) 160 else PUSH_MS, easing = TvEase))
    }
    SideEffect { lastDepth.intValue = stack.size }
    val lastKeyAt = remember { longArrayOf(0L) }
    val barAtPush = remember { booleanArrayOf(false, false) } // [focus was on the tab bar, layer was covered]

    // Entering a page always goes to an explicit element: the page group itself has no restorer, because a
    // restorer redirects *every* request into the group (even one for a specific tile) to its own target.
    LaunchedEffect(splashVisible) {
        if (!splashVisible) {
            delay(if (initialSplash) 40 else 250)
            if (stack.isEmpty()) focusPage(tab)
        }
    }
    // A card picked on the GenTV home: open the target app detail, topic list, installed updates, or tab.
    // Back from pushed routes returns to 首页.
    LaunchedEffect(Unit) {
        app.openLink.collect { link ->
            if (link == null) return@collect
            app.openLink.value = null
            val cat = app.catalog.catalog.value
            when (link) {
                is HomeLink.TabDestination -> {
                    val targetTab = when (link.name) {
                        "charts" -> Tab.Charts
                        "github" -> Tab.GitHub
                        "video" -> Tab.Video
                        "games" -> Tab.Games
                        "tools" -> Tab.Tools
                        "family" -> Tab.Family
                        "search" -> Tab.Search
                        "home" -> Tab.Home
                        else -> null
                    } ?: return@collect
                    splashVisible = false
                    menuFor = null; qr = null
                    stack.clear()
                    showTab(targetTab)
                    scope.launch {
                        withFrameNanos { }; withFrameNanos { }
                        focusPage(targetTab)
                    }
                }
                else -> {
                    val route = when (link) {
                        is HomeLink.App -> Route.Detail(link.id).takeIf { cat.app(link.id) != null }?.also {
                            app.analytics.rememberSlot(link.id, "gentv")
                        }
                        is HomeLink.Topic -> Route.CollectionList(link.id).takeIf { cat.collections.any { it.id == link.id } }
                        HomeLink.Installed -> Route.Installed
                        is HomeLink.TabDestination -> null
                    }
                    if (route == null || stack.lastOrNull() == route) return@collect
                    splashVisible = false
                    menuFor = null; qr = null
                    stack.clear()
                    stack.add(route)
                }
            }
        }
    }
    // Sweeping across the tab bar never builds the pages in between: switch only once focus has rested
    // (briefly for a page that already exists — that switch is just a layer animation).
    LaunchedEffect(Unit) {
        snapshotFlow { pendingTab.value }.collectLatest { t ->
            if (t != tab) { delay(if (t in alive) TAB_SETTLE_BUILT_MS else TAB_SETTLE_MS); go(t) }
        }
    }
    // Build tabs on demand rather than eagerly composing all 8 hidden tabs during Home browsing
    // (eager prewarm caused periodic 150-250ms main-thread frame drops on TV boxes).
    // The tab layer stays composed under detail / list screens; coming back, focus returns to where it was.
    LaunchedEffect(covered) {
        if (covered) { barAtPush[1] = true; barAtPush[0] = tabBarFocused; return@LaunchedEffect }
        if (!barAtPush[1]) return@LaunchedEffect // first launch: handled above
        barAtPush[1] = false
        withFrameNanos { }; withFrameNanos { }
        if (barAtPush[0]) runCatching { tabFocus.getValue(pendingTab.value).requestFocus() }
        else {
            // The exact element we left; if it is gone (e.g. scrolled out of a lazy row), the page's entry element.
            if (focusMemory.getValue(tab).last?.tryFocus() != true) focusPage(tab)
        }
        barAtPush[0] = false
        nav.returnFocus = null
    }
    LaunchedEffect(toast) { if (toast != null) { delay(3200); toast = null } }
    // A new TVBee市场 release: show the update sheet once per release, after the splash & first screen have settled.
    // Dismissed, it stays reachable from 已安装与更新 (menu key).
    LaunchedEffect(splashVisible) {
        if (splashVisible) return@LaunchedEffect
        app.self.entry.collect { e ->
            if (e != null && app.self.announceOnce(e)) {
                delay(1200)
                if (menuFor == null && qr == null && permissionPrompt == null && !exitOpen) {
                    updateOpen = true
                    app.analytics.event("self_update_prompt", mapOf("version" to e.release.tag))
                }
            }
        }
    }

    val list = lists.getValue(tab)
    val atTopState = remember(tab, list, homeScroll) {
        derivedStateOf {
            if (tab == Tab.Home) homeScroll.value < 40
            else list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 40
        }
    }

    BackHandler(enabled = !splashVisible && menuFor == null && qr == null && permissionPrompt == null && !exitOpen) {
        when {
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            !tabBarFocused -> scope.launch {
                if (tab == Tab.Home) homeScroll.animateScrollTo(0) else list.animateScrollToItem(0)
                tabFocus.getValue(tab).requestFocus()
            }
            tab != Tab.Home || pendingTab.value != Tab.Home -> {
                showTab(Tab.Home); scope.launch { tabFocus.getValue(Tab.Home).requestFocus() }
            }
            else -> exitOpen = true
        }
    }

    CompositionLocalProvider(LocalNav provides nav, LocalStats provides stats) {
        Box(
            Modifier
                .fillMaxSize()
                // Low-end: a flat fill is a single clear on the GPU; warm porcelain + subtle honey daylight wash otherwise.
                .then(
                    if (Perf.lite) Modifier.background(Palette.bg)
                    else Modifier.background(Palette.pageBrush).drawWithCache {
                        val wash = Brush.radialGradient(
                            0f to Palette.honeyBright.copy(alpha = 0.085f),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.14f, size.height * 0.06f),
                            radius = size.width * 0.42f,
                        )
                        onDrawBehind { drawRect(wash) }
                    },
                )
                .onPreviewKeyEvent { e ->
                    lastKeyAt[0] = SystemClock.uptimeMillis()
                    if (!splashVisible && e.type == KeyEventType.KeyUp && e.key == Key.Menu && stack.lastOrNull() != Route.Installed) {
                        stack.add(Route.Installed); true
                    } else false
                },
        ) {
            // The tab layer: always composed, only placed (drawn, focusable) while no screen covers it.
            Box(
                Modifier
                    .fillMaxSize()
                    .placedIf { stack.isEmpty() || routeIn.value < 1f }
                    // Not faded: ModulateAlpha fades draw calls but not the shadows of the cards inside, so a fading
                    // layer left their outlines showing through the new screen. It stays opaque under the incoming
                    // screen (which covers it completely) and only recedes a little.
                    .graphicsLayer {
                        val s = if (stack.isEmpty() || Perf.lite) 1f else 1f - PUSH_RECEDE * routeIn.value
                        scaleX = s; scaleY = s
                    }
                    // Between a push and the new screen taking focus, keys must not reach a hidden tile (Back still passes).
                    .onPreviewKeyEvent { e -> stack.isNotEmpty() && e.key != Key.Back }
                    // …nor may focus move into the layer while it fades out under the new screen.
                    .focusProperties { onEnter = { if (stack.isNotEmpty()) cancelFocusChange() } }
                    .focusGroup(),
            ) {
                  // Pages get their own box so a page's zIndex only orders it among pages, always under the tab bar.
                  Box(Modifier.fillMaxSize()) {
                    alive.forEach { t ->
                        key(t) {
                            val entry = entryFocus.getValue(t)
                            TabPage(
                                active = t == tab, shown = t == onScreen, alpha = { pageAlpha.value }, shift = { pageShift.value },
                                covered = covered, warm = { warming == t },
                            ) {
                                CompositionLocalProvider(LocalEntryFocus provides entry, LocalFocusMemory provides focusMemory.getValue(t)) {
                                    Box(Modifier.fillMaxSize().focusRequester(contentFocus.getValue(t)).focusGroup()) {
                                        val l = lists.getValue(t)
                                        when (t) {
                                            Tab.GitHub -> GitHubFeaturedScreen(catalog, states, l)
                                            Tab.Home -> DiscoverScreen(catalog, states, homeScroll)
                                            Tab.Charts -> ChartsScreen(catalog, states, l)
                                            Tab.Video -> SubCategoryTabScreen(catalog, states, l, setOf("video"), VIDEO_SUBS)
                                            Tab.Games -> SubCategoryTabScreen(catalog, states, l, setOf("game"), GAME_SUBS)
                                            Tab.Tools -> SubCategoryTabScreen(catalog, states, l, setOf("tool", "launcher", "screensaver"), TOOL_SUBS)
                                            Tab.Family -> SubCategoryTabScreen(catalog, states, l, setOf("family"), FAMILY_SUBS)
                                            Tab.Search -> SearchScreen(catalog, states, l)
                                        }
                                    }
                                }
                            }
                        }
                    }
                  }
                    TabBar(
                        current = { pendingTab.value },
                        atTop = { atTopState.value },
                        tabBarFocused = tabBarFocused,
                        covered = covered,
                        isSearch = tab == Tab.Search,
                        requesters = tabFocus,
                        onFocusChanged = { tabBarFocused = it },
                        onFocusTab = { pendingTab.value = it },
                        onClickTab = showTab,
                        onDown = {
                            val t = pendingTab.value
                            if (t == tab) focusPage(t)
                            else {
                                // Down before the page caught up: show it now, focus it once it has been composed.
                                showTab(t)
                                scope.launch {
                                    withFrameNanos { }; withFrameNanos { }
                                    focusPage(t)
                                }
                                true
                            }
                        },
                    )
            }
            if (top != null) {
              // Coming back (stack popped) → the tile we left takes focus; pushing a new screen → its entry element.
              val returning = remember(top) { stack.size < lastDepth.intValue && nav.returnFocus != null }
              LaunchedEffect(top) {
                  if (top !is Route.Detail && !returning) { delay(120); runCatching { routeEntry.requestFocus() } }
              }
              CompositionLocalProvider(LocalEntryFocus provides routeEntry) {
               Box(
                   Modifier
                       .fillMaxSize()
                       .graphicsLayer {
                           val t = routeIn.value
                           // Opaque well before the zoom settles, so the page underneath doesn't linger faintly through
                           // the ease-out tail. Never quite 0 while it waits: the layer is drawn (and its offscreen
                           // buffer made) up front.
                           alpha = (t * 1.8f).coerceIn(0.01f, 1f)
                           // Composited as one layer while it fades, so its own shadows fade with it too.
                           compositingStrategy = if (t < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                       }
                       // Its own opaque page background, full screen (not zoomed): nothing underneath shows through.
                       .then(if (Perf.lite) Modifier.background(Palette.bg) else Modifier.background(Palette.pageBrush)),
               ) {
               Box(
                   Modifier.fillMaxSize().graphicsLayer {
                       if (!Perf.lite) { val s = PUSH_FROM + (1f - PUSH_FROM) * routeIn.value; scaleX = s; scaleY = s }
                   },
               ) {
                when (val r = top) {
                    is Route.Detail -> catalog.app(r.appId)?.let { DetailScreen(it, catalog, states) }
                    is Route.CollectionList -> catalog.collections.firstOrNull { it.id == r.id }?.let { c ->
                        AppGridScreen(c.title, c.subtitle, catalog.apps(c.apps), states)
                    }
                    is Route.CategoryList -> AppGridScreen(
                        categoryTitle(r.category),
                        null,
                        catalog.apps.filter {
                            if (r.category == "github") it.isGitHub
                            else if (r.category == "tool") it.category in setOf("tool", "launcher", "screensaver")
                            else it.category == r.category
                        }.sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending { it.popularity }.thenByDescending { it.stars }),
                        states,
                    )
                    is Route.Charts -> ChartsScreen(catalog, states, rememberLazyListState(), initialMode = r.initialMode, topPad = 96)
                    Route.Installed -> InstalledScreen(catalog, states, selfUpdate)
                }
               }
               }
              }
            }

            AnimatedVisibility(
                toast != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp),
                enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                Box(
                    Modifier
                        .graphicsLayer { shadowElevation = 20.dp.toPx(); shape = RoundedCornerShape(50); clip = true }
                        .background(Palette.surface)
                        .padding(horizontal = 40.dp, vertical = 22.dp),
                ) { Txt(toast ?: "", ts(26, 500)) }
            }
            if (splashVisible) {
                SplashOverlay(onFinished = { splashVisible = false })
            }
        }

        menuFor?.let { a -> AppMenu(a, states[a.id], onDismiss = { menuFor = null }) }
        qr?.let { (title, url) -> QrDialog(title, url) { qr = null } }
        if (updateOpen) selfUpdate?.let { s -> UpdateDialog(s, states[s.id]) { updateOpen = false } }
        if (exitOpen) {
            val downloading = states.values.any { it is InstallState.Downloading || it is InstallState.Verifying }
            ExitDialog(
                downloading = downloading,
                onConfirm = {
                    exitOpen = false
                    (context as? Activity)?.finish()
                },
                onDismiss = { exitOpen = false },
            )
        }
        permissionPrompt?.let { prompt ->
            val direct = app.installs.unknownSourcesIsDirect
            val allowUnknownMsg = stringResource(R.string.toast_allow_unknown_in_settings)
            PermissionDialog(
                direct = direct,
                onGo = {
                    permissionPrompt = null
                    if (!app.installs.openUnknownSources(context)) {
                        toast = allowUnknownMsg
                    }
                },
                onContinue = if (!direct) {
                    {
                        permissionPrompt = null
                        app.installs.install(prompt.app, bypassUnknownSources = true)
                    }
                } else null,
                onDismiss = { permissionPrompt = null },
            )
        }
    }
}

private fun FocusRequester.tryFocus(): Boolean = runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)

/** How long focus must rest on a tab before its page is built (the highlight's 240 ms lift finishes first). */
private const val TAB_SETTLE_MS = 220L
/** …and before switching to a page that is already built (only a layer animation). */
private const val TAB_SETTLE_BUILT_MS = 90L
private const val PREWARM_START_MS = 2500L
private const val PUSH_MS = 340
/** A pushed screen grows in from this scale… */
private const val PUSH_FROM = 0.94f
/** …while the tab layer under it shrinks by this much. */
private const val PUSH_RECEDE = 0.03f
private const val PREFETCH_DWELL_MS = 350L
private const val PREWARM_IDLE_MS = 1200L

/** False while a tab page is off screen (another tab, or covered by a pushed screen): endless work should pause. */
val LocalPageActive = compositionLocalOf { true }

/** Measures always (so a hidden page stays built), but places — and so draws and offers focus — only when [show]. */
private fun Modifier.placedIf(show: () -> Boolean) = layout { m, c ->
    val p = m.measure(c)
    layout(p.width, p.height) { if (show()) p.place(0, 0) }
}

/**
 * One kept-alive tab page; switching only changes layer properties, so nothing is rebuilt or re-measured.
 * Only the page [shown] is drawn, with Root's shared [alpha] / [shift] (see the fade-through in Root). The [active]
 * page — the one the tab bar points at — is placed (and so focusable, e.g. on Down) the moment it is chosen,
 * but stays invisible until the page before it has faded out.
 */
@Composable
private fun TabPage(
    active: Boolean, shown: Boolean, alpha: () -> Float, shift: () -> Float, covered: Boolean, warm: () -> Boolean,
    content: @Composable () -> Unit,
) {
    val activeNow = rememberUpdatedState(active)
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(if (shown) 1f else 0f)
            .placedIf { shown || active || warm() }
            // ModulateAlpha: the fade multiplies into each draw instead of rendering the page off-screen first.
            // Alpha 0 (a page waiting for its turn, or one being warmed up) is skipped by the renderer altogether.
            .graphicsLayer {
                this.alpha = if (shown) alpha() else 0f
                translationX = if (shown) shift() * size.width else 0f
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            // A page on its way out must never take focus, even for the instant it is still placed.
            .focusProperties { onEnter = { if (!activeNow.value) cancelFocusChange() } }
            .focusGroup(),
    ) {
        CompositionLocalProvider(LocalPageActive provides (active && !covered), content = content)
    }
}

/** The page being left: quick, so the next one isn't kept waiting. */
private val PageOut get() = tween<Float>(if (Perf.lite) 90 else 110, easing = FastOutLinearInEasing)
/** The page arriving: opacity eases in gently, the glide settles with the focus motion's long soft tail. */
private val PageFadeIn get() = tween<Float>(if (Perf.lite) 180 else 240, easing = LinearOutSlowInEasing)
private val PageGlideIn get() = tween<Float>(if (Perf.lite) 180 else 360, easing = TvEase)

private const val ENTER_SHIFT = 1f / 24
private const val EXIT_SHIFT = 1f / 48

@Composable
fun categoryTitle(c: String) = when (c) {
    "github" -> stringResource(R.string.cat_github)
    "video" -> stringResource(R.string.cat_video)
    "game" -> stringResource(R.string.cat_game)
    "tool" -> stringResource(R.string.cat_tool)
    "family" -> stringResource(R.string.cat_family)
    "launcher" -> stringResource(R.string.cat_launcher)
    "screensaver" -> stringResource(R.string.cat_screensaver)
    else -> stringResource(R.string.cat_default)
}

// ------------------------------------------------------------------ tab bar

@Composable
private fun TabBar(
    current: () -> Tab, atTop: () -> Boolean, tabBarFocused: Boolean, covered: Boolean, isSearch: Boolean,
    requesters: Map<Tab, FocusRequester>,
    onFocusChanged: (Boolean) -> Unit, onFocusTab: (Tab) -> Unit, onClickTab: (Tab) -> Unit, onDown: () -> Boolean,
) {
    val selected = current()
    val visible = atTop() || tabBarFocused
    val focusable = !covered && (visible || isSearch)
    // Show/hide is read only in the layer block: sliding the bar never recomposes Root or the pages.
    val shown = animateFloatAsState(if (visible) 1f else 0f, tween(220, easing = TvEase), label = "tabBar")
    var anyFocused by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().padding(top = 44.dp).graphicsLayer {
            alpha = shown.value; translationY = (-30).dp.toPx() * (1f - shown.value)
        },
        contentAlignment = Alignment.Center,
    ) {
        // Non-focusable miniature TVBee brand signature anchored on the top-left, aligned with the floating tab bar.
        TvBeeMiniMark(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 78.dp),
        )
        Row(
            Modifier
                .graphicsLayer { shadowElevation = 14.dp.toPx(); shape = RoundedCornerShape(50); clip = true }
                .background(Palette.bar)
                .padding(8.dp)
                // Coming up from the page, focus always lands on the current page's tab — never on whichever
                // tab happens to sit above the focused tile (focusing a tab switches pages).
                .focusProperties {
                    onEnter = {
                        if (requestedFocusDirection != FocusDirection.Enter) requesters.getValue(current()).requestFocus()
                    }
                }
                .focusGroup()
                .onFocusChanged { anyFocused = it.hasFocus; onFocusChanged(it.hasFocus) }
                // The page behind the bar spans the whole screen, so geometric focus search can't
                // see it as "below" the tabs: hand focus to the page explicitly.
                .onPreviewKeyEvent { e -> e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown && onDown() },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val tabs = Tab.entries
            tabs.forEachIndexed { idx, t ->
                val prev = tabs[(idx - 1 + tabs.size) % tabs.size]
                val next = tabs[(idx + 1) % tabs.size]
                TabItem(
                    t,
                    selected = t == selected,
                    barFocused = anyFocused,
                    enabled = focusable,
                    requester = requesters.getValue(t),
                    leftTarget = requesters.getValue(prev),
                    rightTarget = requesters.getValue(next),
                    onFocused = { onFocusTab(t) },
                    onClick = { onClickTab(t) },
                )
            }
        }
    }
}

/** Miniature vector TVBee little-bee brand signature (echoing banner.svg: honey squircle + espresso bee + indigo badge). */
@Composable
private fun TvBeeMiniMark(modifier: Modifier = Modifier) {
    val starPath = remember {
        Path().apply {
            moveTo(60f, 54f)
            quadraticTo(62.8f, 63f, 71.8f, 65.8f)
            quadraticTo(62.8f, 68.6f, 60f, 77.6f)
            quadraticTo(57.2f, 68.6f, 48.2f, 65.8f)
            quadraticTo(57.2f, 63f, 60f, 54f)
            close()
        }
    }
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.foundation.Canvas(
            Modifier
                .size(44.dp)
                .graphicsLayer {
                    if (!Perf.lite) shadowElevation = 8.dp.toPx()
                    shape = RoundedCornerShape(13.dp)
                    clip = true
                },
        ) {
            val s = size.width / 120f
            scale(s, s, pivot = Offset.Zero) {
                // Honey-gold squircle canvas
                drawRect(
                    Brush.linearGradient(
                        listOf(Color(0xFFFFE14D), Color(0xFFFFC107), Color(0xFFF59E0B)),
                        start = Offset.Zero,
                        end = Offset(120f, 120f),
                    ),
                    size = Size(120f, 120f),
                )
                // Twin crisp white wings
                drawCircle(Color.White, 15f, Offset(45f, 38f))
                drawCircle(Color.White.copy(alpha = 0.88f), 15f, Offset(77f, 38f))
                // Espresso-black rounded bee body
                drawRoundRect(Palette.espresso, Offset(24f, 42f), Size(72f, 50f), CornerRadius(25f, 25f))
                // Honey-gold stripe
                drawRect(Color(0xFFFFC107), Offset(36f, 44f), Size(9f, 46f))
                // 4-point curated gold star
                drawPath(starPath, Color(0xFFFFD43B))
                // Friendly eye
                drawCircle(Color.White, 6f, Offset(80f, 63f))
                drawCircle(Palette.espresso, 2.2f, Offset(82f, 61f))
                // Bottom-right Starlight Indigo market micro-badge
                drawCircle(Color(0xFFFFCB22), 18f, Offset(93f, 92f))
                drawCircle(Palette.indigo, 14.5f, Offset(93f, 92f))
                drawRoundRect(Color.White, Offset(86.5f, 87.5f), Size(13f, 11f), CornerRadius(2.5f, 2.5f))
            }
        }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt("TVBee", ts(23, 700, Palette.text, tracking = -0.03f))
                Txt(stringResource(R.string.brand_suffix), ts(20, 600, Palette.secondary))
            }
        }
    }
}

@Composable
private fun TabItem(
    t: Tab, selected: Boolean, barFocused: Boolean, enabled: Boolean,
    requester: FocusRequester, leftTarget: FocusRequester, rightTarget: FocusRequester,
    onFocused: () -> Unit, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(240, easing = TvEase), label = "ts")
    Box(
        Modifier
            .focusRequester(requester)
            .focusProperties {
                canFocus = enabled
                left = leftTarget
                right = rightTarget
            }
            .graphicsLayer { val s = 1f + 0.12f * p.value; scaleX = s; scaleY = s }
            .tvClickable(onFocus = { focused = it; if (it) onFocused() }, onClick = onClick)
            .height(62.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Signature TVBee espresso-black focused capsule with soft shadow (echoing the bee's obsidian + honey DNA).
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    alpha = p.value
                    shadowElevation = (18.dp * p.value).toPx()
                    shape = RoundedCornerShape(50)
                    clip = true
                }
                .background(Palette.espresso),
        )
        val color = when {
            focused -> Palette.honeyBright
            selected && !barFocused -> Palette.text
            else -> Palette.tabIdle
        }
        Box(Modifier.padding(horizontal = if (t == Tab.Search) 24.dp else 28.dp)) {
            if (t == Tab.Search) SearchGlyph(color, 30)
            else Txt(stringResource(t.labelRes), ts(28, if (focused || selected) 600 else 500, color))
        }
        // Restrained honey-gold active indicator bar under the current tab while focus is down inside the page.
        if (selected && !barFocused && !focused) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 7.dp)
                    .width(22.dp)
                    .height(3.5.dp)
                    .clip(CircleShape)
                    .background(Palette.honey),
            )
        }
    }
}

@Composable
fun SearchGlyph(color: Color, size: Int) {
    androidx.compose.foundation.Canvas(Modifier.size(size.dp)) {
        val s = this.size.width / 24f
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.4f * s, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(color, 6.5f * s, androidx.compose.ui.geometry.Offset(10.5f * s, 10.5f * s), style = stroke)
        drawLine(color, androidx.compose.ui.geometry.Offset(15.5f * s, 15.5f * s), androidx.compose.ui.geometry.Offset(20f * s, 20f * s), 2.4f * s, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

// ------------------------------------------------------------------ dialogs

@Composable
fun DialogPanel(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DesignScale {
            Box(
                Modifier
                    .graphicsLayer { shadowElevation = 40.dp.toPx(); shape = RoundedCornerShape(34.dp); clip = true }
                    .background(Palette.bg)
                    .padding(48.dp),
            ) { content() }
        }
    }
}

@Composable
private fun AppMenu(app: AppEntry, state: InstallState?, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    val first = remember { FocusRequester() }
    DialogPanel(onDismiss) {
        Column(Modifier.width(560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AppTileArtwork(
                app,
                Modifier.width(320.dp).height(200.dp).graphicsLayer { shape = RoundedCornerShape(16.dp); clip = true; shadowElevation = 12.dp.toPx() },
            )
            Txt(app.name, ts(34, 600), Modifier.padding(top = 26.dp))
            Txt(app.subtitle, ts(22, 400, Palette.secondary), Modifier.padding(top = 6.dp, bottom = 30.dp))
            val primaryLabel = when (state) {
                is InstallState.Installed -> if (state.update) stringResource(R.string.action_update_to, app.release.tag) else stringResource(R.string.action_open)
                is InstallState.Downloading -> stringResource(R.string.action_cancel_download)
                is InstallState.Incompatible -> null
                InstallState.Verifying, InstallState.Installing -> null
                else -> stringResource(R.string.action_get)
            }
            Column(verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (primaryLabel != null) {
                    PillButton(primaryLabel, Modifier.focusRequester(first), minWidth = 460.dp, height = 72.dp) { onDismiss(); nav.primary(app) }
                }
                PillButton(stringResource(R.string.action_view_details), if (primaryLabel == null) Modifier.focusRequester(first) else Modifier, minWidth = 460.dp, height = 72.dp) {
                    onDismiss(); nav.openApp(app, "menu")
                }
                if (state is InstallState.Installed) {
                    PillButton(stringResource(R.string.action_uninstall), minWidth = 460.dp, height = 72.dp) { onDismiss(); nav.uninstall(app) }
                }
                if (app.isGitHub && app.repoUrl.isNotBlank()) {
                    PillButton(stringResource(R.string.action_source_repo), minWidth = 460.dp, height = 72.dp) { onDismiss(); nav.showQr(app.name, app.repoUrl) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

@Composable
private fun QrDialog(title: String, url: String, onDismiss: () -> Unit) {
    val ok = remember { FocusRequester() }
    DialogPanel(onDismiss) {
        Column(Modifier.width(560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt(title, ts(34, 600))
            Txt(
                if ("github.com" in url) stringResource(R.string.qr_scan_github) else stringResource(R.string.qr_scan_source),
                ts(22, 400, Palette.secondary), Modifier.padding(top = 8.dp, bottom = 30.dp),
            )
            Box(Modifier.background(Color.White, RoundedCornerShape(20.dp)).padding(22.dp)) { QrCode(url, 300.dp) }
            Txt(url.removePrefix("https://").removePrefix("http://"), ts(22, 500, Palette.secondary), Modifier.padding(top = 24.dp, bottom = 30.dp), maxLines = 1)
            PillButton(stringResource(R.string.action_ok), Modifier.focusRequester(ok), minWidth = 240.dp, height = 72.dp, onClick = onDismiss)
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { ok.requestFocus() } }
}

@Composable
private fun ExitDialog(downloading: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val confirm = remember { FocusRequester() }
    DialogPanel(onDismiss) {
        Column(Modifier.width(640.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.mipmap.ic_launcher),
                null,
                Modifier.size(88.dp).graphicsLayer {
                    shadowElevation = 12.dp.toPx()
                    shape = RoundedCornerShape(22.dp)
                    clip = false
                },
            )
            Txt(stringResource(R.string.exit_dialog_title), ts(36, 600), Modifier.padding(top = 24.dp))
            Txt(
                stringResource(if (downloading) R.string.exit_dialog_message_downloading else R.string.exit_dialog_message),
                ts(24, 400, Palette.secondary, lineHeight = androidx.compose.ui.unit.TextUnit(36f, androidx.compose.ui.unit.TextUnitType.Sp)),
                Modifier.padding(top = 12.dp, bottom = 36.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                PillButton(stringResource(R.string.exit_btn_confirm), Modifier.focusRequester(confirm), minWidth = 230.dp, height = 72.dp, onClick = onConfirm)
                PillButton(stringResource(R.string.exit_btn_stay), minWidth = 230.dp, height = 72.dp, onClick = onDismiss)
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { confirm.requestFocus() } }
}

@Composable
private fun PermissionDialog(direct: Boolean, onGo: () -> Unit, onContinue: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val go = remember { FocusRequester() }
    DialogPanel(onDismiss) {
        Column(Modifier.width(780.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt(stringResource(R.string.perm_dialog_title), ts(38, 600))
            Txt(
                if (direct) stringResource(R.string.perm_dialog_direct)
                else stringResource(R.string.perm_dialog_indirect),
                ts(26, 400, Palette.secondary, lineHeight = androidx.compose.ui.unit.TextUnit(40f, androidx.compose.ui.unit.TextUnitType.Sp)),
                Modifier.padding(top = 18.dp, bottom = 40.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (onContinue != null) {
                    PillButton(stringResource(R.string.perm_btn_continue), Modifier.focusRequester(go), minWidth = 220.dp, height = 72.dp, onClick = onContinue)
                    PillButton(stringResource(R.string.perm_btn_settings), minWidth = 200.dp, height = 72.dp, onClick = onGo)
                    PillButton(stringResource(R.string.action_cancel), minWidth = 160.dp, height = 72.dp, onClick = onDismiss)
                } else {
                    PillButton(stringResource(R.string.perm_btn_settings), Modifier.focusRequester(go), minWidth = 240.dp, height = 72.dp, onClick = onGo)
                    PillButton(stringResource(R.string.action_maybe_later), minWidth = 240.dp, height = 72.dp, onClick = onDismiss)
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { go.requestFocus() } }
}

/**
 * Takes focus once when this tile is the one we navigated away from. While returning, the tile also
 * becomes the page's entry element, so Compose's automatic re-entry lands here instead of the carousel.
 */
@Composable
fun Modifier.returnFocus(key: String): Modifier {
    // Kept-alive tab pages restore focus through their FocusMemory (see Root); this is for rebuilt list screens.
    if (LocalFocusMemory.current != null) return this
    val nav = LocalNav.current
    val entry = LocalEntryFocus.current
    val req = remember { FocusRequester() }
    val isReturn = nav.returnFocus == key
    // Only the one tile we came back to starts an effect; every other tile on the page stays effect-free.
    if (isReturn) {
        LaunchedEffect(key) {
            delay(30)
            runCatching { req.requestFocus() }
            nav.returnFocus = null
        }
    }
    return (if (isReturn) this.focusRequester(entry) else this).focusRequester(req)
}

@Suppress("unused")
private val unusedSpacer = @Composable { Spacer(Modifier.height(0.dp)) }

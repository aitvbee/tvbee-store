package com.xingxuan.tv.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.layout
import com.xingxuan.tv.ghcp.HomeLink
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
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

private sealed interface QrSheet {
    data class Source(val title: String, val url: String) : QrSheet
    data object Submit : QrSheet
}

sealed interface Route {
    data class Detail(val appId: String) : Route
    data class CollectionList(val id: String) : Route
    data class CategoryList(val category: String) : Route
    data class Charts(val initialMode: Int = 0) : Route
    data object Installed : Route
}

/** Repeated pushes of the same app still have independent focus owners. */
private class RoutePage(val route: Route, val depth: Int) {
    val entry = FocusRequester()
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
    val edgeBounce = remember(scope) { EdgeBounceController(scope) }
    val frame = remember { FocusFrameController() }

    var splashVisible by remember { mutableStateOf(initialSplash) }

    // `tab` is the page on screen; `pendingTab` is the tab under focus. Focus moves only touch `pendingTab`
    // (read inside the tab bar alone), so the highlight reacts at once and Root doesn't recompose per tab;
    // the page follows once focus rests (or immediately on OK / Down).
    var tab by remember { mutableStateOf(Tab.Home) }
    val pendingTab = remember { mutableStateOf(Tab.Home) }
    val stack = remember { mutableStateListOf<RoutePage>() }
    fun push(route: Route) { stack.add(RoutePage(route, stack.size + 1)) }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    var qr by remember { mutableStateOf<QrSheet?>(null) }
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
    val submitFocus = remember { FocusRequester() }
    var tabBarFocused by remember { mutableStateOf(false) }
    // One pair per page: while two pages cross-fade, each keeps its own requesters, so focus can't land in the outgoing one.
    val contentFocus = remember { Tab.entries.associateWith { FocusRequester() } }
    val entryFocus = remember { Tab.entries.associateWith { FocusRequester() } }
    val focusMemory = remember { Tab.entries.associateWith { FocusMemory() } }

    // Tab pages are built once and then kept: switching only animates layers. `alive` is the build order.
    val alive = remember { mutableStateListOf(Tab.Home) }
    val go: (Tab) -> Unit = { t ->
        if (t != tab) {
            if (t !in alive) alive.add(t)
            tab = t
        }
    }
    val showTab: (Tab) -> Unit = { t -> pendingTab.value = t; go(t) }
    val focusPage: (Tab) -> Boolean = { t -> entryFocus.getValue(t).tryFocus() || contentFocus.getValue(t).tryFocus() }

    // Deferred entry must not steal focus after the user has already changed tabs or opened a screen.
    val entryJob = remember { arrayOfNulls<Job>(1) }
    fun enterWhenPlaced(t: Tab) {
        entryJob[0]?.cancel()
        edgeBounce.suppress()
        entryJob[0] = scope.launch {
            repeat(6) {
                withFrameNanos { }
                if (tab != t || pendingTab.value != t || stack.isNotEmpty() || frame.dialogs > 0) return@launch
                if (frame.focused?.page == t || focusPage(t)) return@launch
            }
        }
    }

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
            open = ::push,
            selectTab = { t ->
                stack.clear()
                showTab(t)
                enterWhenPlaced(t)
            },
            menu = { menuFor = it }, showQr = { t, u -> qr = QrSheet.Source(t, u) },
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
    val page = stack.lastOrNull()
    val covered = page != null
    val top = page?.route
    val routes = updateTransition(page, label = "routes")
    val tabs = updateTransition(tab, label = "tabs")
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
    val barAtPush = remember { booleanArrayOf(false, false) } // [focus was on the tab bar, layer was covered]

    // Entering a page always goes to an explicit element: the page group itself has no restorer, because a
    // restorer redirects *every* request into the group (even one for a specific tile) to its own target.
    LaunchedEffect(splashVisible) {
        if (!splashVisible) {
            delay(if (initialSplash) 40 else 250)
            if (stack.isEmpty() && frame.focused == null && frame.dialogs == 0) focusPage(tab)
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
                    enterWhenPlaced(targetTab)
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
                    if (route == null || stack.lastOrNull()?.route == route) return@collect
                    splashVisible = false
                    menuFor = null; qr = null
                    stack.clear()
                    push(route)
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
        if (barAtPush[0]) tabFocus.getValue(pendingTab.value).tryFocus()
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
                tabFocus.getValue(tab).tryFocus()
            }
            tab != Tab.Home || pendingTab.value != Tab.Home -> {
                showTab(Tab.Home); scope.launch { tabFocus.getValue(Tab.Home).tryFocus() }
            }
            else -> exitOpen = true
        }
    }

    LaunchedEffect(tab, page) { edgeBounce.suppress(DEPTH_MS.toLong()) }

    CompositionLocalProvider(
        LocalNav provides nav, LocalStats provides stats, LocalEdgeBounce provides edgeBounce,
        LocalFocusFrame provides frame,
    ) {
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
        ) {
          // A settled destination starts a fresh flight. Switching layers keeps the same motion.
          val motion = if (!splashVisible && routes.currentState === page && !routes.isRunning &&
              (covered || tabBarFocused || (tabs.currentState == tab && !tabs.isRunning))
          ) {
              rememberFocusFrameMotion(
                  frame, page = page?.entry ?: tab, allowBar = !covered,
                  scrolling = { !covered && (if (tab == Tab.Home) homeScroll.isScrollInProgress else list.isScrollInProgress) },
                  fallback = {
                      if (page != null) page.entry.tryFocus()
                      else focusPage(tab) || tabFocus.getValue(tab).tryFocus()
                  },
              )
          } else null
          if (motion != null && !covered && tab == Tab.Charts) {
              FocusFrameLayer(motion, Modifier.matchParentSize(), behindContent = true)
          }
          // All motion is confined to descendants of this foreground host.
          Box(
            Modifier.fillMaxSize()
                .edgeBounceHost(edgeBounce, frame)
                .onPreviewKeyEvent { e ->
                    if (!splashVisible && e.type == KeyEventType.KeyUp && e.key == Key.Menu && stack.lastOrNull()?.route != Route.Installed) {
                        push(Route.Installed); true
                    } else false
                },
        ) {
            // The tab layer: always composed, only placed (drawn, focusable) while no screen covers it.
            Box(
                Modifier
                    .fillMaxSize()
                    .placedIf { stack.isEmpty() || routes.currentState == null }
                    // Between a push and the new screen taking focus, keys must not reach a hidden tile (Back still passes).
                    .onPreviewKeyEvent { e -> stack.isNotEmpty() && e.key != Key.Back }
                    // …nor may focus move into the layer while it fades out under the new screen.
                    .focusProperties { onEnter = { if (stack.isNotEmpty()) cancelFocusChange() } }
                    .focusGroup(),
            ) {
                TabPages(tabs, tab, alive) { t ->
                    CompositionLocalProvider(
                        LocalEntryFocus provides entryFocus.getValue(t), LocalFocusMemory provides focusMemory.getValue(t),
                        LocalFramePage provides t, LocalPageActive provides (t == tab && !covered),
                    ) {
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
                TabBar(
                    current = { pendingTab.value },
                    atTop = { atTopState.value },
                    barHasFocus = { tabBarFocused },
                    covered = covered,
                    isSearch = tab == Tab.Search,
                    requesters = tabFocus,
                    submitFocus = submitFocus,
                    onSubmitFocused = { pendingTab.value = tab },
                    onSubmit = { qr = QrSheet.Submit },
                    onFocusChanged = { tabBarFocused = it },
                    onFocusTab = { pendingTab.value = it },
                    onClickTab = showTab,
                    onDown = {
                        val t = pendingTab.value
                        if (t != tab) {
                            showTab(t)
                            enterWhenPlaced(t)
                        } else if (!focusPage(t)) enterWhenPlaced(t)
                        true
                    },
                )
            }
            // The lower layer stays opaque. Only the upper page needs a fading render layer.
            routes.AnimatedContent(
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val spec = tween<Float>(DEPTH_MS, easing = FastOutSlowInEasing)
                    val depth = targetState?.depth ?: 0
                    val transform = if (depth < (initialState?.depth ?: 0)) {
                        EnterTransition.None togetherWith (fadeOut(spec) + scaleOut(spec, targetScale = 0.97f))
                    } else {
                        (fadeIn(spec) + scaleIn(spec, initialScale = 0.96f)) togetherWith ExitTransition.KeepUntilTransitionsFinished
                    }
                    transform.apply { targetContentZIndex = depth.toFloat() }.using(null)
                },
            ) { scene ->
                if (scene == null) return@AnimatedContent
                val active = scene === page
                LaunchedEffect(active) {
                    if (!active) return@LaunchedEffect
                    // A restored tile gets first choice. Never reset a D-pad move made during entry.
                    withFrameNanos { }
                    withFrameNanos { }
                    if (stack.lastOrNull() === scene && frame.dialogs == 0 && frame.focused?.page !== scene.entry) {
                        scene.entry.tryFocus()
                    }
                }
                CompositionLocalProvider(
                    LocalEntryFocus provides scene.entry, LocalFramePage provides scene.entry, LocalPageActive provides active,
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .onPreviewKeyEvent { !active && it.key != Key.Back }
                            .focusProperties { onEnter = { if (!active) cancelFocusChange() } }
                            .focusGroup()
                            .then(if (Perf.lite) Modifier.background(Palette.bg) else Modifier.background(Palette.pageBrush)),
                    ) {
                        // A pushed chart has its own opaque background above the tab layer.
                        if (active && scene.route is Route.Charts && motion != null) {
                            FocusFrameLayer(motion, Modifier.matchParentSize(), behindContent = true)
                        }
                        when (val r = scene.route) {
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
          }
          if (splashVisible) {
              SplashOverlay(onFinished = { splashVisible = false })
          } else if (motion != null) {
              FocusFrameLayer(motion, Modifier.matchParentSize())
          }
        }

        menuFor?.let { a -> AppMenu(a, states[a.id], onDismiss = { menuFor = null }) }
        when (val sheet = qr) {
            is QrSheet.Source -> QrDialog(sheet.title, sheet.url) { qr = null }
            QrSheet.Submit -> SubmitAppDialog {
                qr = null
                scope.launch {
                    withFrameNanos { }
                    if (qr == null && stack.isEmpty()) submitFocus.tryFocus()
                }
            }
            null -> Unit
        }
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

/** How long focus must rest on a tab before its page is built (the highlight's 240 ms lift finishes first). */
private const val TAB_SETTLE_MS = 220L
/** …and before switching to a page that is already built (only a layer animation). */
private const val TAB_SETTLE_BUILT_MS = 90L
private const val TAB_MS = 190
private const val DEPTH_MS = 220
private const val PREFETCH_DWELL_MS = 350L

/** False while a tab page is off screen (another tab, or covered by a pushed screen): endless work should pause. */
val LocalPageActive = compositionLocalOf { true }

/** Measures always (so a hidden page stays built), but places — and so draws and offers focus — only when [show]. */
private fun Modifier.placedIf(show: () -> Boolean) = layout { m, c ->
    val p = m.measure(c)
    layout(p.width, p.height) { if (show()) p.place(0, 0) }
}

/** Move the same composition between AnimatedContent and unplaced storage. This preserves
 * search text, shelf positions and focus memory without composing intermediate tabs. */
@Composable
private fun TabPages(tabs: Transition<Tab>, selected: Tab, alive: List<Tab>, content: @Composable (Tab) -> Unit) {
    val latest by rememberUpdatedState(content)
    val pages = remember { Tab.entries.associateWith { t -> movableContentOf { latest(t) } } }
    val previous = if (tabs.currentState != selected || tabs.isRunning) tabs.segment.initialState else null
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.placedIf { false }.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()) {
            alive.forEach { t ->
                if (t != selected && t != previous) key(t) { pages.getValue(t)() }
            }
        }
        tabs.AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { (EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished).using(null) },
        ) { t ->
            // During a reversal there can be older exit slots. Only the latest pair may draw.
            if (t != selected && t != previous) return@AnimatedContent
            val entering = t == selected
            val search = t == Tab.Search
            val other = if (entering) previous ?: selected else selected
            val direction = if (t.ordinal > other.ordinal) 1f else -1f
            val progress = transition.animateFloat(
                transitionSpec = { tween(if (search) DEPTH_MS else TAB_MS, easing = FastOutSlowInEasing) },
                label = "tabVisibility",
            ) { if (it == EnterExitState.Visible) 1f else 0f }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        // One layer-only clock for opacity and travel. No per-frame layout or size animation.
                        alpha = progress.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        if (search) {
                            val scale = 1f - (if (entering) 0.04f else 0.03f) * (1f - alpha)
                            scaleX = scale
                            scaleY = scale
                        } else {
                            translationX = direction * 22.dp.toPx() * (1f - alpha)
                        }
                    }
                    .onPreviewKeyEvent { !entering && it.key != Key.Back }
                    .focusProperties { onEnter = { if (!entering) cancelFocusChange() } }
                    .focusGroup(),
            ) { pages.getValue(t)() }
        }
    }
}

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

private val TabHeight = 62.dp

@Composable
private fun TabBar(
    current: () -> Tab, atTop: () -> Boolean, barHasFocus: () -> Boolean, covered: Boolean, isSearch: Boolean,
    requesters: Map<Tab, FocusRequester>, submitFocus: FocusRequester,
    onSubmitFocused: () -> Unit, onSubmit: () -> Unit,
    onFocusChanged: (Boolean) -> Unit, onFocusTab: (Tab) -> Unit, onClickTab: (Tab) -> Unit, onDown: () -> Boolean,
) {
    val selected = current()
    val tabBarFocused = barHasFocus()
    val visible = atTop() || tabBarFocused
    val focusable = !covered && (visible || isSearch)
    // Show/hide is read only in the layer block: sliding the bar never recomposes Root or the pages.
    val shown = animateFloatAsState(if (visible) 1f else 0f, tween(220, easing = TvEase), label = "tabBar")
    var submitFocused by remember { mutableStateOf(false) }
    val tabs = Tab.entries
    val labels = tabs.map { stringResource(it.labelRes) }
    // Leave equal space for the brand and the action. Long translations use less padding, not clipped labels.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val horizontalInset = 24.dp
    val labelPadding = remember(labels, measurer, density) {
        val widths = labels.dropLast(1).sumOf { measurer.measure(it, ts(28, 600), softWrap = false).size.width }
        with(density) {
            val fixed = horizontalInset * 2 + 4.dp * tabs.lastIndex + TabHeight // outer insets, gaps, search
            ((1056.dp - fixed - widths.toDp()) / (2 * tabs.lastIndex)).coerceIn(8.dp, 26.dp)
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 64.dp, start = 90.dp, end = 90.dp)
            .graphicsLayer {
                alpha = shown.value
                translationY = (-30).dp.toPx() * (1f - shown.value)
            }
            // The action shares the tab group's Down/Up behaviour without becoming a page.
            .onFocusChanged { onFocusChanged(it.hasFocus) }
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection != FocusDirection.Enter) requesters.getValue(current()).tryFocus()
                }
            }
            .focusGroup()
            .onPreviewKeyEvent { e -> e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown && onDown() },
        contentAlignment = Alignment.Center,
    ) {
        TvBeeMiniMark(Modifier.align(Alignment.CenterStart))
        Row(
            Modifier
                .graphicsLayer { shadowElevation = 14.dp.toPx(); shape = CircleShape; clip = true }
                .background(Palette.bar)
                .padding(horizontal = horizontalInset, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEachIndexed { idx, t ->
                TabItem(
                    t, labels[idx], labelPadding,
                    selected = t == selected,
                    barFocused = tabBarFocused && !submitFocused,
                    enabled = focusable,
                    requester = requesters.getValue(t),
                    leftTarget = tabs.getOrNull(idx - 1)?.let(requesters::getValue) ?: FocusRequester.Cancel,
                    rightTarget = tabs.getOrNull(idx + 1)?.let(requesters::getValue) ?: submitFocus,
                    onFocused = { onFocusTab(t) },
                    onClick = { onClickTab(t) },
                )
            }
        }
        SubmitAppButton(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .focusRequester(submitFocus)
                .focusProperties {
                    canFocus = focusable
                    left = requesters.getValue(Tab.Search)
                    right = FocusRequester.Cancel
                },
            onFocus = {
                submitFocused = it
                // Sweeping past Search to submit must not switch pages behind the dialog.
                if (it) onSubmitFocused()
            },
            onClick = onSubmit,
        )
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
                .size(64.dp)
                .graphicsLayer {
                    if (!Perf.lite) shadowElevation = 8.dp.toPx()
                    shape = RoundedCornerShape(18.dp)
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Txt("TVBee", ts(34, 700, Palette.text, tracking = -0.03f))
                Txt(stringResource(R.string.brand_suffix), ts(32, 600, Palette.text))
            }
        }
    }
}

@Composable
private fun TabItem(
    t: Tab, label: String, labelPadding: Dp, selected: Boolean, barFocused: Boolean, enabled: Boolean,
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
            .tvClickable(
                scale = { 1f + 0.06f * p.value },
                frameShape = if (t == Tab.Search) FocusFrameShape.Circle else FocusFrameShape.Pill,
                onFocus = { focused = it; if (it) onFocused() }, onClick = onClick,
            )
            .then(if (t == Tab.Search) Modifier.size(TabHeight) else Modifier.height(TabHeight)),
        contentAlignment = Alignment.Center,
    ) {
        // Signature TVBee espresso-black focused capsule with soft shadow (echoing the bee's obsidian + honey DNA).
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val lift = p.value
                    alpha = lift
                    shadowElevation = (18.dp * lift).toPx()
                    shape = CircleShape
                    clip = true
                }
                .background(Palette.espresso),
        )
        val color = when {
            focused -> Palette.honeyBright
            selected && !barFocused -> Palette.text
            else -> Palette.tabIdle
        }
        if (t == Tab.Search) SearchGlyph(color, 30)
        else Txt(
            label, ts(28, if (focused || selected) 600 else 500, color),
            Modifier.padding(horizontal = labelPadding), maxLines = 1,
        )
        // Restrained honey-gold active indicator bar under the current tab while focus is down inside the page.
        if (selected && !barFocused && !focused) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 7.dp)
                    .width(22.dp)
                    .height(3.5.dp)
                    .background(Palette.honey, CircleShape),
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

/** Keep the window (and its focus ownership) through the last exit frame. All close
 * paths, including Back, run their action exactly once after the card has faded. */
@Composable
internal fun DialogPanel(
    onDismiss: () -> Unit,
    surface: Color = Palette.bg,
    padding: Dp = 48.dp,
    dimAmount: Float = 0.32f,
    content: @Composable (initial: FocusRequester, close: (() -> Unit) -> Unit) -> Unit,
) {
    val parent = LocalFocusFrame.current
    DisposableEffect(parent) {
        if (parent != null) parent.dialogs++
        onDispose { if (parent != null) parent.dialogs-- }
    }
    var afterExit by remember { mutableStateOf<(() -> Unit)?>(null) }
    val close: (() -> Unit) -> Unit = remember { { action -> if (afterExit == null) afterExit = action } }
    val dismiss by rememberUpdatedState(onDismiss)
    Dialog(onDismissRequest = { close(dismiss) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DesignScale {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            DisposableEffect(window) {
                // The scrim is drawn below the panel. Avoid a second, abrupt platform dim.
                window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window?.setWindowAnimations(0)
                onDispose { }
            }
            val scope = rememberCoroutineScope()
            val edgeBounce = remember(scope) { EdgeBounceController(scope) }
            val frame = remember { FocusFrameController() }
            val progress = remember { Animatable(0f) }
            var settled by remember { mutableStateOf(false) }
            val closing = afterExit != null
            val initial = remember { FocusRequester() }
            val windowFocused = LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(windowFocused, closing) {
                if (!windowFocused || closing) return@LaunchedEffect
                repeat(4) {
                    withFrameNanos { }
                    if (frame.focused != null || initial.tryFocus()) return@LaunchedEffect
                }
            }
            LaunchedEffect(closing) {
                progress.animateTo(if (closing) 0f else 1f, tween(180, easing = FastOutSlowInEasing))
                if (closing) afterExit?.invoke() else settled = true
            }
            Box(
                Modifier.fillMaxSize()
                    .drawBehind { drawRect(Color.Black, alpha = dimAmount * progress.value) }
                    .onPreviewKeyEvent { afterExit != null },
                contentAlignment = Alignment.Center,
            ) {
                Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { close(dismiss) } })
                Box(
                    Modifier
                        .edgeBounceHost(edgeBounce, frame)
                        .pointerInput(Unit) { detectTapGestures { } } // absorb taps inside the card
                        .graphicsLayer {
                            alpha = progress.value
                            scaleX = 0.94f + 0.06f * alpha
                            scaleY = scaleX
                            shadowElevation = if (Perf.lite) 0f else 40.dp.toPx()
                            shape = RoundedCornerShape(34.dp)
                            clip = true
                        }
                        .background(surface)
                        .padding(padding),
                ) {
                    CompositionLocalProvider(
                        LocalEdgeBounce provides edgeBounce, LocalFocusFrame provides frame,
                        LocalFramePage provides null, LocalFocusMemory provides null,
                    ) { content(initial, close) }
                }
                if (settled && !closing) {
                    rememberFocusFrameMotion(frame)?.let { FocusFrameLayer(it, Modifier.matchParentSize()) }
                }
            }
        }
    }
}

@Composable
private fun AppMenu(app: AppEntry, state: InstallState?, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    DialogPanel(onDismiss) { first, close ->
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
                    PillButton(primaryLabel, Modifier.focusRequester(first), minWidth = 460.dp, height = 72.dp) { close { onDismiss(); nav.primary(app) } }
                }
                PillButton(stringResource(R.string.action_view_details), if (primaryLabel == null) Modifier.focusRequester(first) else Modifier, minWidth = 460.dp, height = 72.dp) {
                    close { onDismiss(); nav.openApp(app, "menu") }
                }
                if (state is InstallState.Installed) {
                    PillButton(stringResource(R.string.action_uninstall), minWidth = 460.dp, height = 72.dp) { close { onDismiss(); nav.uninstall(app) } }
                }
                if (app.isGitHub && app.repoUrl.isNotBlank()) {
                    PillButton(stringResource(R.string.action_source_repo), minWidth = 460.dp, height = 72.dp) { close { onDismiss(); nav.showQr(app.name, app.repoUrl) } }
                }
            }
        }
    }
}

@Composable
private fun QrDialog(title: String, url: String, onDismiss: () -> Unit) {
    DialogPanel(onDismiss) { ok, close ->
        Column(Modifier.width(560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt(title, ts(34, 600))
            Txt(
                if ("github.com" in url) stringResource(R.string.qr_scan_github) else stringResource(R.string.qr_scan_source),
                ts(22, 400, Palette.secondary), Modifier.padding(top = 8.dp, bottom = 30.dp),
            )
            QrCode(url, 344.dp, Modifier.clip(RoundedCornerShape(20.dp)))
            Txt(url.removePrefix("https://").removePrefix("http://"), ts(22, 500, Palette.secondary), Modifier.padding(top = 24.dp, bottom = 30.dp), maxLines = 1)
            PillButton(stringResource(R.string.action_ok), Modifier.focusRequester(ok), minWidth = 240.dp, height = 72.dp, onClick = { close(onDismiss) })
        }
    }
}

@Composable
private fun ExitDialog(downloading: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    DialogPanel(onDismiss) { confirm, close ->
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
                PillButton(stringResource(R.string.exit_btn_confirm), Modifier.focusRequester(confirm).lockRowEdges(first = true), minWidth = 230.dp, height = 72.dp, onClick = { close(onConfirm) })
                PillButton(stringResource(R.string.exit_btn_stay), Modifier.lockRowEdges(last = true), minWidth = 230.dp, height = 72.dp, onClick = { close(onDismiss) })
            }
        }
    }
}

@Composable
private fun PermissionDialog(direct: Boolean, onGo: () -> Unit, onContinue: (() -> Unit)? = null, onDismiss: () -> Unit) {
    DialogPanel(onDismiss) { go, close ->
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
                    PillButton(stringResource(R.string.perm_btn_continue), Modifier.focusRequester(go).lockRowEdges(first = true), minWidth = 220.dp, height = 72.dp, onClick = { close(onContinue) })
                    PillButton(stringResource(R.string.perm_btn_settings), minWidth = 200.dp, height = 72.dp, onClick = { close(onGo) })
                    PillButton(stringResource(R.string.action_cancel), Modifier.lockRowEdges(last = true), minWidth = 160.dp, height = 72.dp, onClick = { close(onDismiss) })
                } else {
                    PillButton(stringResource(R.string.perm_btn_settings), Modifier.focusRequester(go).lockRowEdges(first = true), minWidth = 240.dp, height = 72.dp, onClick = { close(onGo) })
                    PillButton(stringResource(R.string.action_maybe_later), Modifier.lockRowEdges(last = true), minWidth = 240.dp, height = 72.dp, onClick = { close(onDismiss) })
                }
            }
        }
    }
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
    val isReturn = LocalPageActive.current && nav.returnFocus == key
    // Only the one tile we came back to starts an effect; every other tile on the page stays effect-free.
    if (isReturn) {
        LaunchedEffect(key) {
            delay(30)
            if (req.tryFocus()) nav.returnFocus = null
        }
    }
    return (if (isReturn) this.focusRequester(entry) else this).focusRequester(req)
}

@Suppress("unused")
private val unusedSpacer = @Composable { Spacer(Modifier.height(0.dp)) }

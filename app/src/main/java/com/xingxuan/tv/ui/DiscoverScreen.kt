@file:OptIn(ExperimentalFoundationApi::class)

package com.xingxuan.tv.ui

import android.app.Activity
import android.util.Log
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xingxuan.tv.R
import com.xingxuan.tv.data.AppLocale
import com.xingxuan.tv.data.LanguageMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.data.formatStars
import com.xingxuan.tv.install.InstallState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Sub-category definitions for each top-level tab. */
val VIDEO_SUBS: List<Pair<String, Int>> = listOf(
    "vod_main" to R.string.sub_vod_main,
    "theater_player" to R.string.sub_theater_player,
    "music_ktv" to R.string.sub_music_ktv,
    "clean_client" to R.string.sub_clean_client,
    "opera_sports" to R.string.sub_opera_sports,
)

val GAME_SUBS: List<Pair<String, Int>> = listOf(
    "cloud_stream" to R.string.sub_cloud_stream,
    "emulator" to R.string.sub_emulator,
    "casual_board" to R.string.sub_casual_board,
    "action_rpg" to R.string.sub_action_rpg,
)

val TOOL_SUBS: List<Pair<String, Int>> = listOf(
    "cast_transfer" to R.string.sub_cast_transfer,
    "cloud_nas" to R.string.sub_cloud_nas,
    "launcher_screen" to R.string.sub_launcher_screen,
    "system_net" to R.string.sub_system_net,
    "input_office" to R.string.sub_input_office,
    "commercial" to R.string.sub_commercial,
)

val FAMILY_SUBS: List<Pair<String, Int>> = listOf(
    "kids_early" to R.string.sub_kids_early,
    "k12_study" to R.string.sub_k12_study,
    "fitness_dance" to R.string.sub_fitness_dance,
    "smart_home" to R.string.sub_smart_home,
    "news_finance" to R.string.sub_news_finance,
)

@Composable
fun PageColumn(
    list: LazyListState, top: Int = 172,
    spec: androidx.compose.foundation.gestures.BringIntoViewSpec? = null,
    content: PageListScope.() -> Unit,
) {
    val pageSpec = spec ?: remember { PivotBringIntoView(0.3f) }
    val scope = rememberCoroutineScope()
    val scroller = remember(list) { PageScroller(list, scope) }
    scroller.spec = pageSpec
    val active = LocalPageActive.current
    LaunchedEffect(active) { if (!active) scroller.stop() }
    val itemModifier = remember(scroller) { PageScrollElement(scroller) }
    val firstItemModifier = remember(scroller) { PageScrollElement(scroller, first = true) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pageSpec) {
        LazyColumn(
            Modifier.fillMaxSize().onPlaced { scroller.viewport = it }, state = list,
            contentPadding = PaddingValues(top = top.dp, bottom = 140.dp),
        ) { PageListScope(this, itemModifier, firstItemModifier, list, scope).content() }
    }
}

@Composable
fun DiscoverScreen(catalog: Catalog, states: Map<String, InstallState>, scroll: ScrollState) {
    val nav = LocalNav.current
    val picks = remember(catalog) { catalog.apps(catalog.picks) }
    val ghApps = remember(catalog) {
        catalog.apps.filter { it.isGitHub }
            .sortedWith(compareByDescending<AppEntry> { it.id == "gentv" }.thenByDescending { it.stars })
    }
    val ghTop10 = remember(ghApps) { ghApps.take(10) }
    val collectionApps = remember(catalog) { catalog.collections.associate { it.id to catalog.apps(it.apps) } }
    val zndsCount = remember(catalog) { catalog.apps.count { !it.isGitHub } }
    val hotApps = remember(catalog) {
        catalog.apps.filter { !it.isGitHub && it.tier < 2 }
            .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending { it.popularity })
            .take(12)
    }
    val recent = remember(catalog) {
        catalog.apps.filter { !it.isGitHub && it.tier < 2 }
            .sortedByDescending { it.release.publishedAt }
            .take(12)
    }
    val chartShortcuts = listOf(
        stringResource(R.string.chart_shortcut_overall) to 0,
        stringResource(R.string.chart_shortcut_video) to 1,
        stringResource(R.string.chart_shortcut_music) to 2,
        stringResource(R.string.chart_shortcut_tool) to 4,
        stringResource(R.string.chart_shortcut_github) to 5,
    )
    val ossBadge = stringResource(R.string.badge_opensource)
    // Mount the 2 above-the-fold sections immediately for fast startup, then stage the remaining 7 sections
    // 1 per idle frame so vertical scrolling never triggers mid-scroll LazyRow/AppTile composition stalls
    // or disposes shelves when scrolling back up.
    var mounted by remember { mutableIntStateOf(2) }
    LaunchedEffect(Unit) {
        while (mounted < 9) {
            withFrameNanos { }
            delay(50)
            mounted += 1
        }
    }
    val pageSpec = remember { PivotBringIntoView(0.3f) }
    val scope = rememberCoroutineScope()
    val scroller = remember(scroll) { PageScroller(scroll, scope) }
    scroller.spec = pageSpec
    val active = LocalPageActive.current
    LaunchedEffect(active) { if (!active) scroller.stop() }
    val itemModifier = remember(scroller) { PageScrollElement(scroller) }
    val firstItemModifier = remember(scroller) { PageScrollElement(scroller, first = true) }
    val atTopState = remember(scroll) { derivedStateOf { scroll.value < 40 } }

    CompositionLocalProvider(LocalBringIntoViewSpec provides pageSpec) {
        Column(
            Modifier
                .fillMaxSize()
                .onPlaced { scroller.viewport = it }
                .verticalScroll(scroll)
                .padding(top = 172.dp, bottom = 140.dp),
        ) {
            Box(firstItemModifier) { FeaturedCarousel(catalog, states, atTop = { atTopState.value }) }
            if (mounted >= 2) {
                Box(itemModifier) {
                    Shelf(stringResource(R.string.home_picks_title), stringResource(R.string.home_picks_subtitle), sparkle = Palette.honey) {
                        items(picks, key = { it.id }, contentType = { "app_tile" }) { a ->
                            AppTile(
                                a, "picks/${a.id}",
                                caption = a.subtitle,
                                tag = if (a.isGitHub) ossBadge else a.primaryBadge,
                                badge = (states[a.id] as? InstallState.Installed)?.update == true,
                            )
                        }
                    }
                }
            }
            if (mounted >= 3) {
                Box(itemModifier) {
                    Shelf(stringResource(R.string.home_github_title), stringResource(R.string.home_github_subtitle), sparkle = Palette.indigo) {
                        itemsIndexed(ghTop10, key = { _, a -> a.id }, contentType = { _, _ -> "app_tile" }) { i, a ->
                            AppTile(
                                a, "gh/${a.id}",
                                caption = "★ ${formatStars(a.stars)} · ${a.subCategoryLabel}",
                                rank = i + 1,
                                tag = "GitHub",
                                badge = (states[a.id] as? InstallState.Installed)?.update == true,
                            )
                        }
                    }
                }
            }
            if (mounted >= 4) {
                Box(itemModifier) {
                    Shelf(stringResource(R.string.home_collections_title), stringResource(R.string.home_collections_subtitle, catalog.collections.size), gap = 48.dp) {
                        items(catalog.collections, key = { it.id }, contentType = { "collection" }) { c ->
                            val k = "collection/${c.id}"
                            Box(Modifier.returnFocus(k)) {
                                CollectionCard(c, collectionApps[c.id].orEmpty()) { nav.returnFocus = k; nav.open(Route.CollectionList(c.id)) }
                            }
                        }
                    }
                }
            }
            if (mounted >= 5) {
                Box(itemModifier) {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
                        SectionTitle(stringResource(R.string.home_charts_title), stringResource(R.string.home_charts_subtitle))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 120.dp).padding(top = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            chartShortcuts.forEachIndexed { index, (label, m) ->
                                PillButton(label, Modifier.lockRowEdges(index == 0, index == chartShortcuts.lastIndex), height = 58.dp) { nav.open(Route.Charts(m)) }
                            }
                        }
                    }
                }
            }
            if (mounted >= 6) {
                Box(itemModifier) {
                    Shelf(stringResource(R.string.home_hot_title), stringResource(R.string.home_hot_subtitle)) {
                        itemsIndexed(hotApps, key = { _, a -> a.id }, contentType = { _, _ -> "app_tile" }) { i, a ->
                            AppTile(
                                a, "hot/${a.id}",
                                caption = if (a.isGitHub) "★ ${formatStars(a.stars)} · ${a.subCategoryLabel}" else "${a.subCategoryLabel} · ${a.subtitle.take(9)}",
                                rank = i + 1,
                                tag = if (a.isGitHub) ossBadge else null,
                                badge = (states[a.id] as? InstallState.Installed)?.update == true,
                            )
                        }
                    }
                }
            }
            if (mounted >= 7) {
                Box(itemModifier) {
                    Shelf(stringResource(R.string.home_recent_title), stringResource(R.string.home_recent_subtitle)) {
                        items(recent, key = { it.id }, contentType = { "app_tile" }) { a ->
                            AppTile(
                                a, "recent/${a.id}",
                                caption = "${timeAgo(a.release.publishedAt)} · ${a.release.tag.take(16)}",
                                tag = if (a.isGitHub) ossBadge else null,
                                badge = (states[a.id] as? InstallState.Installed)?.update == true,
                            )
                        }
                    }
                }
            }
            if (mounted >= 8) {
                Box(itemModifier) { CategoryRow(catalog) }
            }
            if (mounted >= 9) {
                Box(itemModifier) {
                    Txt(
                        stringResource(R.string.home_footer, catalog.apps.size, ghApps.size, zndsCount),
                        ts(22, 400, Palette.tertiary), Modifier.fillMaxWidth().padding(top = 70.dp).padding(horizontal = 120.dp),
                    )
                }
            }
        }
    }
}

/** Dedicated flagship tab for GitHub open-source curated apps. */
@Composable
fun GitHubFeaturedScreen(catalog: Catalog, states: Map<String, InstallState>, list: LazyListState) {
    val ghAll = remember(catalog) { catalog.apps.filter { it.isGitHub } }
    val filters = listOf(
        "all" to stringResource(R.string.gh_filter_all, ghAll.size),
        "clean_client" to stringResource(R.string.gh_filter_clean),
        "theater_player" to stringResource(R.string.gh_filter_theater),
        "game" to stringResource(R.string.gh_filter_game),
        "tool" to stringResource(R.string.gh_filter_tool),
        "launcher_screen" to stringResource(R.string.gh_filter_launcher),
        "stars" to stringResource(R.string.gh_filter_stars),
    )
    val noAdsBadge = stringResource(R.string.badge_opensource_noads)
    var selected by remember { mutableStateOf("all") }
    val filtered = remember(ghAll, selected) {
        val base = when (selected) {
            "all", "stars" -> ghAll
            "clean_client" -> ghAll.filter { it.subCategory == "clean_client" || it.subCategory == "music_ktv" }
            "theater_player" -> ghAll.filter { it.subCategory == "theater_player" }
            "game" -> ghAll.filter { it.category == "game" }
            "tool" -> ghAll.filter { it.category == "tool" || it.category == "family" }
            "launcher_screen" -> ghAll.filter { it.subCategory == "launcher_screen" }
            else -> ghAll
        }
        if (selected == "all" || selected == "launcher_screen") {
            base.sortedWith(compareByDescending<AppEntry> { it.id == "gentv" }.thenByDescending { it.stars })
        } else {
            base.sortedByDescending { it.stars }
        }
    }
    PageColumn(list, top = 168) {
        item("gh_header", contentType = "gh_header") {
            Column(Modifier.padding(bottom = 16.dp)) {
                SectionTitle(stringResource(R.string.tab_github), stringResource(R.string.gh_subtitle, ghAll.size), sparkle = Palette.indigo)
                Spacer(Modifier.height(22.dp))
                FilterPillBar(filters, selected, onSelect = { selected = it })
            }
        }
        tileGrid(
            "gh_$selected", filtered, entry = false, rank = selected == "stars",
            caption = { a ->
                val lic = a.license.takeIf { it.isNotBlank() && it != "NOASSERTION" && it != "NONE" }
                if (lic != null) "★ ${formatStars(a.stars)} · $lic" else "★ ${formatStars(a.stars)} · ${a.subCategoryLabel}"
            },
            tag = { a -> if ("noads" in a.tags) noAdsBadge else "GitHub" },
            badge = { (states[it.id] as? InstallState.Installed)?.update == true },
        )
    }
}

/** Category tab with 2-level Pill sub-category filtering and tier-aware ordering (B-tier commercial folded to bottom). */
@Composable
fun SubCategoryTabScreen(
    catalog: Catalog,
    states: Map<String, InstallState>,
    list: LazyListState,
    categories: Set<String>,
    subDefs: List<Pair<String, Int>>,
) {
    val catApps = remember(catalog, categories) {
        catalog.apps.filter { !it.isGitHub && it.category in categories }
    }
    val allLabel = stringResource(R.string.sub_filter_all, catApps.size)
    val subLabels = subDefs.map { (key, resId) -> key to stringResource(resId) }
    val filters = remember(catApps, allLabel, subLabels) {
        val listOut = mutableListOf("all" to allLabel)
        subLabels.forEach { (key, label) ->
            val count = catApps.count { it.subCategory == key }
            if (count > 0) listOut.add(key to "$label ($count)")
        }
        listOut
    }
    val ossBadge = stringResource(R.string.badge_opensource)
    val proBadge = stringResource(R.string.badge_commercial)
    var selected by remember { mutableStateOf("all") }
    val shown = remember(catApps, selected) {
        val subset = if (selected == "all") catApps else catApps.filter { it.subCategory == selected }
        subset.sortedWith(
            compareByDescending<AppEntry> { it.id == "gentv" }
                .thenBy { it.tier }
                .thenByDescending { it.popularity }
                .thenByDescending { it.stars }
        )
    }
    PageColumn(list, top = 168) {
        item("sub_bar", contentType = "sub_bar") {
            Column(Modifier.padding(bottom = 14.dp)) {
                FilterPillBar(filters, selected, onSelect = { selected = it })
            }
        }
        tileGrid(
            "cat_${categories.first()}_$selected", shown, entry = false,
            caption = { a ->
                if (a.isGitHub) "★ ${formatStars(a.stars)} · ${a.subtitle.take(12)}"
                else if (selected == "all") "${a.subCategoryLabel} · ${a.subtitle.take(11)}"
                else a.subtitle
            },
            tag = { a -> if (a.isGitHub) ossBadge else if ("commercial" in a.tags) proBadge else null },
            badge = { (states[it.id] as? InstallState.Installed)?.update == true },
        )
    }
}

@Composable
private fun FilterPillBar(
    items: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val entry = LocalEntryFocus.current
    val keys = remember(items) { items.map { it.first } }
    val requesters = remember(keys) { keys.associateWith { FocusRequester() } }
    val pad = with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.toPx() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember(pad) { RowBringIntoView(pad) }) {
        LazyRow(
            Modifier
                .fillMaxWidth()
                .focusProperties {
                    onEnter = {
                        if (requestedFocusDirection != FocusDirection.Enter) {
                            requesters[selected]?.let { runCatching { it.requestFocus() } }
                        }
                    }
                }
                .focusGroup(),
            contentPadding = PaddingValues(horizontal = 120.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.first }, contentType = { _, _ -> "filter" }) { idx, (key, label) ->
                val isSelected = key == selected || (selected !in requesters && idx == 0)
                val pillMod = Modifier
                    .lockRowEdges(first = idx == 0, last = idx == items.lastIndex)
                    .focusRequester(requesters.getValue(key))
                    .then(if (isSelected) Modifier.focusRequester(entry) else Modifier)
                PillButton(
                    label,
                    modifier = pillMod,
                    height = 54.dp,
                    selected = key == selected,
                    onFocus = { if (it) onSelect(key) },
                    onClick = { onSelect(key) },
                )
            }
        }
    }
}

@Composable
private fun FeaturedCarousel(catalog: Catalog, states: Map<String, InstallState>, atTop: () -> Boolean) {
    val nav = LocalNav.current
    val entry = LocalEntryFocus.current
    val features = remember(catalog, states) {
        val pool = catalog.featured.mapNotNull { f -> catalog.app(f.app)?.let { f to it } }
        // Use in-memory install states instead of synchronous PackageManager Binder IPC on the UI thread.
        val uninstalled = pool.filter { (_, app) -> states[app.id] !is InstallState.Installed }
        // Exclude locally installed apps and pick up to 5 from the Hero pool; fall back to pool.take(5) if all are installed.
        (if (uninstalled.isNotEmpty()) uninstalled else pool).take(5)
    }
    if (features.isEmpty()) return
    val featureKey = remember(features) { features.joinToString(",") { it.second.id } }
    LaunchedEffect(featureKey) {
        Log.i("Hero", "active(${features.size}): ${features.joinToString { "${it.second.id}(${it.second.name})" }}")
    }
    key(featureKey) {
        val n = features.size
        // Endless carousel: a long virtual strip that starts in the middle, so there is always a neighbour on both sides.
        val virtual = n * 1000
        val startAt = n * 500
        val row = rememberLazyListState(initialFirstVisibleItemIndex = startAt)
        var index by remember { mutableIntStateOf(startAt) }
        var focused by remember { mutableStateOf(false) }

        // Auto-advance like the App Store while the carousel isn't being browsed — and only while the page
        // sits at the top, so a carousel scroll never competes with the user scrolling the shelves below.
        val isAtTop = atTop()
        // …and only while the page is on screen (tab pages are kept alive in the background).
        val pageActive = LocalPageActive.current
        LaunchedEffect(focused, isAtTop, pageActive, n) {
            while (!focused && isAtTop && pageActive && n > 1) {
                delay(7000)
                index += 1
                row.animateScrollToItem(index)
            }
        }
        Column(Modifier.fillMaxWidth().graphicsLayer().onFocusChanged { focused = it.hasFocus }) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoView) {
                LazyRow(
                    Modifier.fillMaxWidth().height(432.dp), state = row,
                    contentPadding = PaddingValues(horizontal = 435.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                ) {
                    items(virtual, key = { it }, contentType = { "banner" }) { i ->
                        val (f, app) = features[i % n]
                        val isEntry by remember(i) { derivedStateOf { i == index } }
                        val m = if (isEntry) Modifier.focusRequester(entry) else Modifier
                        Box(m.returnFocus("featured/$i")) {
                            FeaturedBanner(app, f, onFocus = { if (it) { index = i; nav.prefetch(app) } }) { nav.openApp(app, "featured/$i") }
                        }
                    }
                }
            }
            if (n > 1) CarouselDots(n) { index % n }
        }
    }
}

/** The strip has a fixed height. Its animated widths and colours only invalidate this drawing. */
@Composable
private fun CarouselDots(count: Int, selected: () -> Int) {
    val current = selected()
    val widths = List(count) { i ->
        animateDpAsState(if (i == current) 30.dp else 10.dp, tween(300, easing = TvEase), label = "dot")
    }
    val colors = List(count) { i ->
        animateColorAsState(if (i == current) Palette.honey else Palette.dot, label = "dotc")
    }
    Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(10.dp).graphicsLayer()) {
        val pad = 6.dp.roundToPx()
        val total = widths.sumOf { it.value.roundToPx() + 2 * pad }
        var x = ((size.width - total) / 2f).roundToInt() + pad
        for (slot in 0 until count) {
            val i = if (layoutDirection == LayoutDirection.Ltr) slot else count - 1 - slot
            val w = widths[i].value.roundToPx()
            drawRoundRect(colors[i].value, Offset(x.toFloat(), 0f), Size(w.toFloat(), size.height), CornerRadius(size.height / 2f))
            x += w + 2 * pad
        }
    }
}

@Composable
private fun CategoryRow(catalog: Catalog) {
    val nav = LocalNav.current
    val items = remember(catalog) {
        listOf(
            Triple("github", Tab.GitHub, catalog.apps.count { it.isGitHub }),
            Triple("video", Tab.Video, catalog.apps.count { !it.isGitHub && it.category == "video" }),
            Triple("game", Tab.Games, catalog.apps.count { !it.isGitHub && it.category == "game" }),
            Triple("tool", Tab.Tools, catalog.apps.count { !it.isGitHub && it.category in setOf("tool", "launcher", "screensaver") }),
            Triple("family", Tab.Family, catalog.apps.count { !it.isGitHub && it.category == "family" }),
        )
    }
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        SectionTitle(stringResource(R.string.home_all_categories))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 120.dp).padding(top = 30.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            items.forEachIndexed { index, (c, targetTab, n) ->
                val k = "category/$c"
                CategoryCard(c, n, Modifier.weight(1f).lockRowEdges(index == 0, index == items.lastIndex).returnFocus(k)) {
                    nav.returnFocus = k
                    nav.selectTab(targetTab)
                }
            }
        }
    }
}

/** Per-category look: two-tone gradient (light → deep) and the oversized word set into the card. */
private class CategoryLook(val word: String, val light: Color, val deep: Color)

private val categoryLooks = mapOf(
    "github" to CategoryLook("OPEN", Color(0xFF4F5D75), Color(0xFF151926)),
    "video" to CategoryLook("MOVIE", Color(0xFFFF8A65), Color(0xFFD81B60)),
    "game" to CategoryLook("PLAY", Color(0xFF3DDBA6), Color(0xFF0B7F74)),
    "tool" to CategoryLook("TOOLS", Color(0xFF5CB8FF), Color(0xFF1D55D0)),
    "family" to CategoryLook("HOME", Color(0xFFFFB648), Color(0xFFE2522A)),
    "screensaver" to CategoryLook("DREAM", Color(0xFFFFB648), Color(0xFFE2522A)),
)

private val CategoryTitle = ts(32, 600, Color.White, tracking = -0.01f)
private val CategoryCount = ts(21, 500, Color.White.copy(alpha = 0.8f))

// System Roboto Black: a static font, so the outline has no overlapping-contour seams (variable Geist does).
private val CategoryWord = ts(82, 900, tracking = -0.02f).copy(
    fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
    brush = Brush.verticalGradient(0.2f to Color.White.copy(alpha = 0.7f), 0.95f to Color.White.copy(alpha = 0f)),
    drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f),
)

@Composable
private fun CategoryCard(category: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val look = categoryLooks[category] ?: CategoryLook("APPS", Color(0xFF9AA4B8), Color(0xFF4C566A))
    LiftCard(modifier.height(196.dp), RoundedCornerShape(24.dp), cornerRadius = 24.dp, focusedScale = 1.07f, focusElevation = 30.dp, onClick = onClick) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(look.light, look.deep), start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite),
            ),
        )
        androidx.compose.foundation.text.BasicText(
            look.word,
            Modifier.align(Alignment.BottomStart)
                .wrapContentSize(Alignment.BottomStart, unbounded = true)
                .offset(x = 18.dp, y = 22.dp),
            style = CategoryWord,
            maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible,
        )
        Column(Modifier.padding(start = 26.dp, top = 24.dp)) {
            Txt(categoryTitle(category), CategoryTitle, maxLines = 1)
            Txt(stringResource(R.string.count_apps, count), CategoryCount, Modifier.padding(top = 6.dp), maxLines = 1)
        }
    }
}

/** Move one row at a time, even when focus search could see a different row via beyond-bounds
 * layout. Only attached cells own requesters. A queued move is bound to the original focus owner. */
private class GridFocus(
    private val list: LazyListState, private val firstRow: Int, private val cols: Int,
    private val scope: CoroutineScope,
) {
    private val cells = mutableMapOf<Int, FocusRequester>()
    private var pending: Job? = null
    private var pendingIndex = -1
    private var pendingStep = 0

    @Composable
    fun cell(index: Int, count: Int): Modifier {
        val requester = remember { FocusRequester() }
        val frame = LocalFocusFrame.current
        val bounce = LocalEdgeBounce.current
        DisposableEffect(this, index) {
            cells[index] = requester
            onDispose {
                if (pendingIndex == index) pending?.cancel()
                if (cells[index] === requester) cells.remove(index)
            }
        }
        return Modifier.focusRequester(requester).onFocusChanged {
            if (!it.isFocused && pendingIndex == index) pending?.cancel()
        }.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val step = when (event.key) {
                Key.DirectionUp -> -1
                Key.DirectionDown -> 1
                else -> return@onPreviewKeyEvent false
            }
            // A held key cannot restart a pending hand-off on every repeat.
            if (pending?.isActive == true) {
                if (pendingIndex == index && step == pendingStep) {
                    bounce?.suppress()
                    return@onPreviewKeyEvent true
                }
                pending?.cancel()
            }
            val row = index / cols
            val next = row + step
            val destination = adjacentGridIndex(index, step, cols, count)
            if (destination == null) {
                // Up can reach the selected filter or keyboard. Installed has settings below the grid.
                return@onPreviewKeyEvent step > 0 && firstRow + next >= list.layoutInfo.totalItemsCount
            }
            fun move(): Boolean {
                // During a pivot scroll the destination often has no cell yet. Avoid observing
                // or scanning layoutInfo until a requester is actually available.
                val cell = cells[destination] ?: return false
                return list.layoutInfo.visibleItemsInfo.any { it.index == firstRow + next } && cell.tryFocus()
            }
            if (move()) return@onPreviewKeyEvent true
            val source = frame?.focused
            fun stillHere() = frame?.focused === source && (frame?.dialogs ?: 0) == 0 && cells[index] === requester
            bounce?.suppress()
            pendingIndex = index
            pendingStep = step
            pending = scope.launch {
                // One waiter for the entire burst. Keep the frame budget independent of refresh
                // rate, including the two frames allowed for a new pivot scroll to start.
                for (attempt in 1..12) {
                    withFrameNanos { }
                    if (!stillHere() || move()) return@launch
                    if (attempt >= 2 && !list.isScrollInProgress) break
                }
                val current = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstRow + row } ?: return@launch
                list.animateScrollBy(step * current.size.toFloat(), tween(110, easing = TvEase))
                withFrameNanos { }
                if (stillHere()) move()
            }
            true
        }
    }
}

/** 4-up grid of app tiles inside a page column. */
fun PageListScope.tileGrid(
    keyPrefix: String, apps: List<AppEntry>, width: Int = 384, cols: Int = 4, startPad: Int = 120,
    caption: (AppEntry) -> String = { it.subtitle }, rank: Boolean = false, badge: (AppEntry) -> Boolean = { false },
    tag: (AppEntry) -> String? = { null },
    entry: Boolean = true,
    onClick: ((AppEntry, String) -> Unit)? = null,
) {
    val rowCount = (apps.size + cols - 1) / cols
    val grid = GridFocus(list, itemCount, cols, pageScope)
    items(
        rowCount,
        key = { r -> "$keyPrefix/row$r" },
        contentType = { r -> minOf(cols, apps.size - r * cols) },
    ) { r ->
        val start = r * cols
        val end = minOf(start + cols, apps.size)
        Row(
            Modifier.fillMaxWidth().padding(start = startPad.dp, top = 30.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
        ) {
            val entryReq = LocalEntryFocus.current
            for (i in start until end) {
                val c = i - start
                val a = apps[i]
                val k = "$keyPrefix/${a.id}"
                key(a.id) {
                    AppTile(
                        a, k, width = width.dp, caption = caption(a),
                        rank = if (rank) i + 1 else null, badge = badge(a), tag = tag(a),
                        modifier = grid.cell(i, apps.size).lockRowEdges(first = i == start, last = i == end - 1)
                            .then(if (entry && r == 0 && c == 0) Modifier.focusRequester(entryReq) else Modifier),
                        onClick = onClick?.let { fn -> { fn(a, k) } },
                    )
                }
            }
        }
    }
}

@Composable
fun AppGridScreen(title: String, subtitle: String?, apps: List<AppEntry>, states: Map<String, InstallState>) {
    val list = rememberLazyListState()
    val ossBadge = stringResource(R.string.badge_opensource)
    PageColumn(list, top = 96) {
        item("title", contentType = "title") {
            Column(Modifier.padding(horizontal = 120.dp)) {
                Txt(title, ts(56, 600, tracking = -0.01f))
                if (subtitle != null) Txt(subtitle, ts(26, 400, Palette.secondary), Modifier.padding(top = 10.dp))
                Spacer(Modifier.height(10.dp))
            }
        }
        tileGrid(
            "grid", apps,
            tag = { a -> if (a.isGitHub) ossBadge else null },
            badge = { (states[it.id] as? InstallState.Installed)?.update == true },
        )
    }
}

@Composable
fun InstalledScreen(catalog: Catalog, states: Map<String, InstallState>, self: AppEntry?) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val list = rememberLazyListState()
    val installed = catalog.apps.filter { states[it.id] is InstallState.Installed }
    val updates = installed.filter { (states[it.id] as InstallState.Installed).update }
    val app = context.applicationContext as com.xingxuan.tv.XingXuanApp
    val analytics = app.analytics
    val consent by analytics.consent.collectAsState()
    val currentLang = remember { AppLocale.readMode(context) }
    val switchLang: (LanguageMode) -> Unit = { mode ->
        if (mode != currentLang) {
            AppLocale.setMode(context, mode)
            app.installs.refreshAll()
            (context as? Activity)?.recreate()
        }
    }
    val updateCaptionFmt = stringResource(R.string.installed_can_update, "%s")
    val analyticsOnMsg = stringResource(R.string.toast_analytics_on)
    val analyticsOffMsg = stringResource(R.string.toast_analytics_off)
    PageColumn(list, top = 96) {
        item("title", contentType = "title") {
            Column(Modifier.padding(horizontal = 120.dp)) {
                Txt(stringResource(R.string.installed_title), ts(56, 600, tracking = -0.01f))
                Txt(
                    when {
                        installed.isEmpty() -> stringResource(R.string.installed_empty)
                        updates.isEmpty() -> stringResource(R.string.installed_summary_all_latest, installed.size)
                        else -> stringResource(R.string.installed_summary_updates, installed.size, updates.size)
                    },
                    ts(26, 400, Palette.secondary), Modifier.padding(top = 10.dp, bottom = 20.dp),
                )
                if (self != null) SelfUpdateCard(self, states[self.id])
                if (updates.isNotEmpty()) {
                    PillButton(stringResource(R.string.action_update_all), minWidth = 260.dp) { updates.forEach { nav.installs.install(it) } }
                }
            }
        }
        tileGrid(
            "installed", installed, entry = self == null, // with an update of 星选 TV itself, its button is entered first
            caption = { a -> (states[a.id] as InstallState.Installed).let { if (it.update) updateCaptionFmt.format(a.release.tag.take(14)) else "v${it.versionName.take(18)}" } },
            badge = { (states[it.id] as? InstallState.Installed)?.update == true },
        )
        item("settings", contentType = "settings") {
            Column(Modifier.padding(horizontal = 120.dp).padding(top = 40.dp)) {
                Txt(stringResource(R.string.settings_language_title), ts(34, 600))
                Txt(
                    stringResource(R.string.settings_language_desc),
                    ts(24, 400, Palette.secondary, lineHeight = androidx.compose.ui.unit.TextUnit(36f, androidx.compose.ui.unit.TextUnitType.Sp)),
                    Modifier.padding(top = 10.dp, bottom = 24.dp).width(1300.dp),
                )
                LanguageSelector(currentLang, isEntry = self == null && installed.isEmpty(), onSelect = switchLang)
                if (analytics.available) {
                    Txt(stringResource(R.string.settings_analytics_title), ts(34, 600), Modifier.padding(top = 44.dp))
                    Txt(
                        stringResource(R.string.settings_analytics_desc),
                        ts(24, 400, Palette.secondary, lineHeight = androidx.compose.ui.unit.TextUnit(36f, androidx.compose.ui.unit.TextUnitType.Sp)),
                        Modifier.padding(top = 10.dp, bottom = 28.dp).width(1300.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        PillButton(stringResource(R.string.action_enable), Modifier.lockRowEdges(first = true), height = 64.dp, selected = consent) { analytics.setConsent(true); nav.toast(analyticsOnMsg) }
                        PillButton(stringResource(R.string.action_disable), Modifier.lockRowEdges(last = true), height = 64.dp, selected = !consent) { analytics.setConsent(false); nav.toast(analyticsOffMsg) }
                    }
                }
                Txt(stringResource(R.string.settings_footer_note), ts(22, 400, Palette.tertiary), Modifier.padding(top = 40.dp))
                Txt(
                    if (self == null) stringResource(R.string.settings_version_latest, com.xingxuan.tv.BuildConfig.VERSION_NAME)
                    else stringResource(R.string.settings_version, com.xingxuan.tv.BuildConfig.VERSION_NAME),
                    ts(22, 400, Palette.tertiary), Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

/** Equal columns keep Up/Down predictable. Clamp the fourth column into the shorter final row. */
@Composable
private fun LanguageSelector(current: LanguageMode, isEntry: Boolean, onSelect: (LanguageMode) -> Unit) {
    val rows = remember { LanguageMode.entries.chunked(4) }
    val requesters = remember { LanguageMode.entries.associateWith { FocusRequester() } }
    val entry = LocalEntryFocus.current
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        rows.forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                row.forEachIndexed { col, mode ->
                    val selected = mode == current
                    PillButton(
                        text = stringResource(mode.label),
                        modifier = Modifier
                            .width(308.dp)
                            .focusRequester(requesters.getValue(mode))
                            .then(if (isEntry && selected) Modifier.focusRequester(entry) else Modifier)
                            .lockRowEdges(first = col == 0, last = col == row.lastIndex)
                            .focusProperties {
                                rows.getOrNull(rowIndex - 1)?.let { up = requesters.getValue(it[col]) }
                                rows.getOrNull(rowIndex + 1)?.let { down = requesters.getValue(it[minOf(col, it.lastIndex)]) }
                            },
                        height = 64.dp,
                        selected = selected,
                        onClick = { onSelect(mode) },
                    )
                }
            }
        }
    }
}

/** TVBee市场's own update, above the installed apps: what's new and the same Get / progress button as a detail page. */
@Composable
private fun SelfUpdateCard(self: AppEntry, state: InstallState?) {
    val nav = LocalNav.current
    val status = when (state) {
        is InstallState.Downloading -> when {
            state.bytes == 0L -> stringResource(R.string.self_update_connecting)
            state.total > 0L -> stringResource(R.string.self_update_downloading_total, com.xingxuan.tv.data.formatSize(state.bytes), com.xingxuan.tv.data.formatSize(state.total))
            else -> stringResource(R.string.self_update_downloading_bytes, com.xingxuan.tv.data.formatSize(state.bytes))
        }
        InstallState.Verifying -> stringResource(R.string.self_update_verifying)
        InstallState.Installing -> stringResource(R.string.self_update_installing)
        is InstallState.Failed -> state.message
        is InstallState.Incompatible -> state.reason
        else -> self.release.notes.take(3).joinToString("　").ifEmpty { stringResource(R.string.self_update_current_ver, com.xingxuan.tv.BuildConfig.VERSION_NAME) }
    }
    Row(
        Modifier.padding(bottom = 28.dp).width(1300.dp).clip(RoundedCornerShape(24.dp)).background(Palette.cardSolid)
            .padding(horizontal = 40.dp, vertical = 30.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(36.dp),
    ) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(com.xingxuan.tv.R.mipmap.ic_launcher), null,
            Modifier.size(96.dp),
        )
        Column(Modifier.weight(1f)) {
            Txt(stringResource(R.string.self_update_card_title, self.release.tag.take(16)), ts(32, 600))
            Txt(status, ts(24, 400, Palette.secondary), Modifier.padding(top = 8.dp), maxLines = 1)
            Txt(stringResource(R.string.self_update_card_hint, com.xingxuan.tv.BuildConfig.VERSION_NAME),
                ts(22, 400, Palette.tertiary), Modifier.padding(top = 6.dp), maxLines = 1)
        }
        GetButton(state, Modifier.focusRequester(LocalEntryFocus.current)) { nav.showUpdate() }
    }
}

@Suppress("unused")
private val keepSize = Modifier.size(0.dp)

@Suppress("unused")
private fun keepAlign() = Alignment.Center

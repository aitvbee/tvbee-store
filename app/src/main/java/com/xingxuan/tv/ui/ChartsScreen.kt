@file:OptIn(ExperimentalFoundationApi::class)

package com.xingxuan.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.xingxuan.tv.R
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.data.formatDownloads
import com.xingxuan.tv.data.formatStars
import com.xingxuan.tv.install.InstallState
import kotlinx.coroutines.launch

private data class ChartBoard(
    val id: String,
    @StringRes val labelRes: Int,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val accent: Color,
    val isGitHubBoard: Boolean = false,
)

private val CHART_BOARDS = listOf(
    ChartBoard("overall", R.string.chart_overall_label, R.string.chart_overall_title, R.string.chart_overall_subtitle, Color(0xFFC8860B)),
    ChartBoard("video", R.string.chart_video_label, R.string.chart_video_title, R.string.chart_video_subtitle, Color(0xFFE11D48)),
    ChartBoard("music", R.string.chart_music_label, R.string.chart_music_title, R.string.chart_music_subtitle, Color(0xFF7C3AED)),
    ChartBoard("game", R.string.chart_game_label, R.string.chart_game_title, R.string.chart_game_subtitle, Color(0xFF059669)),
    ChartBoard("tool", R.string.chart_tool_label, R.string.chart_tool_title, R.string.chart_tool_subtitle, Color(0xFF2563EB)),
    ChartBoard("github", R.string.chart_github_label, R.string.chart_github_title, R.string.chart_github_subtitle, Color(0xFF334155), isGitHubBoard = true),
)

// Sculptural metallic gradients for TOP 1 / 2 / 3 breakout numerals
private val NUM_GOLD = listOf(Color(0xFFF6C84C), Color(0xFFD69310), Color(0xFF8F5902))
private val NUM_SILVER = listOf(Color(0xFFB4BFCE), Color(0xFF7B8798), Color(0xFF475569))
private val NUM_BRONZE = listOf(Color(0xFFEC9B63), Color(0xFFCC6B2B), Color(0xFF8A370B))

/**
 * Minimalist Swiss-Apple Editorial Leaderboard with 3D Breakout Numerals ("数字出画"):
 *  - Zone 1: 3×3 unified grid (TOP 1–9, single-digit sculptural numerals only!) keeping total height ~630dp
 *    so all 9 enlarged cards breathe generously above the fold on 1080p TV.
 *  - Every card displays its category as a delicate glassmorphic capsule in the top-right corner,
 *    with enlarged 16:10 Apple TV tiles and clean editorial typography.
 *  - Zone 2: TOP 10–30 ranked 4-up Apple TV tile grid with deterministic 3-col ↔ 4-col D-pad routing.
 */
@Composable
fun ChartsScreen(
    catalog: Catalog,
    states: Map<String, InstallState>,
    list: LazyListState,
    initialMode: Int = 0,
    topPad: Int = 148,
) {
    val startIdx = initialMode.coerceIn(0, CHART_BOARDS.lastIndex)
    var boardIdx by remember { mutableIntStateOf(startIdx) }
    val board = CHART_BOARDS[boardIdx]
    val nav = LocalNav.current
    val stats = LocalStats.current
    val scope = rememberCoroutineScope()

    val apps = remember(catalog, boardIdx, stats) {
        val rankScore: (AppEntry) -> Long = { it.popularity.toLong() + (stats[it.id]?.recent7d ?: 0L) * 35L }
        when (board.id) {
            "overall" -> catalog.apps.filter { !it.isGitHub && it.tier < 2 }
                .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore))
                .take(30)
            "video" -> catalog.apps.filter { !it.isGitHub && it.category == "video" && it.subCategory != "music_ktv" && it.tier < 2 }
                .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore))
                .take(30)
            "music" -> catalog.apps.filter { !it.isGitHub && it.subCategory == "music_ktv" && it.tier < 2 }
                .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore))
                .take(30)
            "game" -> catalog.apps.filter { !it.isGitHub && it.category == "game" && it.tier < 2 }
                .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore))
                .take(30)
            "tool" -> catalog.apps.filter { !it.isGitHub && it.category in setOf("tool", "launcher", "screensaver", "family") && it.tier < 2 }
                .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore))
                .take(30)
            else -> catalog.apps.filter { it.isGitHub }
                .sortedByDescending { it.stars }
                .take(30)
        }
    }

    val accentAnim by animateColorAsState(board.accent, tween(360, easing = TvEase), label = "chartAccent")
    val pillRequesters = remember { List(CHART_BOARDS.size) { FocusRequester() } }
    // Live map of currently attached rank cards (1-based rank -> FocusRequester) so cross-row jumps never crash.
    val rankRequesters = remember(board.id) { mutableMapOf<Int, FocusRequester>() }
    val total = apps.size

    fun tryFocusRank(targetRank: Int): Boolean {
        val req = rankRequesters[targetRank] ?: return false
        return runCatching { req.requestFocus(); true }.getOrDefault(false)
    }

    fun focusActivePill(): Boolean {
        if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) {
            scope.launch { list.animateScrollToItem(0) }
        }
        return runCatching { pillRequesters[boardIdx].requestFocus(); true }.getOrDefault(false)
    }

    /** Deterministic D-pad key handler for any card at 1-based [rank] in [1..total]. */
    fun Modifier.chartCardDpad(rank: Int): Modifier = this.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val inTop9 = rank <= 9
        val rowStart = if (inTop9) ((rank - 1) / 3) * 3 + 1 else 10 + ((rank - 10) / 4) * 4
        val cols = if (inTop9) 3 else 4
        val col = rank - rowStart
        val rowEnd = minOf(total, rowStart + cols - 1)
        when (e.key) {
            Key.DirectionLeft -> {
                if (col == 0) true else tryFocusRank(rank - 1)
            }
            Key.DirectionRight -> {
                if (rank >= rowEnd) true else tryFocusRank(rank + 1)
            }
            Key.DirectionUp -> {
                when {
                    rank <= 3 -> focusActivePill()
                    inTop9 -> tryFocusRank(rank - 3)
                    rank in 10..13 -> {
                        // 4-column Row 4 (#10..#13) -> 3-column Row 3 (#7..#9)
                        val target = when (rank) {
                            10 -> 7
                            11 -> 8
                            else -> 9
                        }.coerceAtMost(total)
                        tryFocusRank(target)
                    }
                    else -> tryFocusRank(rank - 4)
                }
            }
            Key.DirectionDown -> {
                when {
                    rowEnd >= total -> true // Bottom row: lock focus cleanly instead of escaping
                    rank <= 6 -> {
                        val nextRowStart = rowStart + 3
                        val target = minOf(total, nextRowStart + col)
                        tryFocusRank(target)
                    }
                    rank in 7..9 -> {
                        // 3-column Row 3 (#7..#9) -> 4-column Row 4 (#10..#13)
                        val target = when (rank) {
                            7 -> 10
                            8 -> 11
                            else -> 13
                        }.coerceAtMost(total)
                        // If Row 4 isn't composed yet (off-screen), return false so LazyColumn scrolls it in.
                        tryFocusRank(target)
                    }
                    else -> {
                        val nextRowStart = rowStart + 4
                        val target = minOf(total, nextRowStart + col)
                        tryFocusRank(target)
                    }
                }
            }
            else -> false
        }
    }

    val top3 = apps.take(3)
    val mid6 = apps.drop(3).take(6)   // #4 .. #9 (2 spacious 3-column rows)
    val rest = apps.drop(9)           // #10 .. #30

    PageColumn(list, top = topPad) {
        // ---- Minimal Editorial Header + 6-Board Selector
        item("charts_header") {
            Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 120.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Txt(stringResource(board.titleRes), ts(40, 700, Palette.text, tracking = -0.025f), maxLines = 1)
                        Txt(stringResource(board.subtitleRes), ts(20, 400, Palette.secondary), Modifier.padding(bottom = 4.dp), maxLines = 1)
                    }
                    Txt("TOP ${apps.size}", ts(22, 600, Palette.tertiary, tracking = 0.06f), Modifier.padding(bottom = 4.dp))
                }
                Spacer(Modifier.height(16.dp))
                ChartBoardSelector(
                    boards = CHART_BOARDS,
                    selectedIdx = boardIdx,
                    requesters = pillRequesters,
                    onSelect = { idx ->
                        if (idx != boardIdx) {
                            boardIdx = idx
                            nav.analytics.event("chart_switch", mapOf("board" to CHART_BOARDS[idx].id))
                        }
                        if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) {
                            scope.launch { list.animateScrollToItem(0) }
                        }
                    },
                    onDownToFirst = { tryFocusRank(1) },
                )
            }
        }

        // ---- Row 1: TOP 1 · 2 · 3 — Enlarged cards (214dp) with giant metallic breakout numerals (1 / 2 / 3)
        if (top3.isNotEmpty()) {
            item("charts_top3_${board.id}") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 120.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                ) {
                    top3.forEachIndexed { idx, app ->
                        val rank = idx + 1
                        val req = remember(board.id, rank) { FocusRequester() }
                        DisposableEffect(board.id, rank) {
                            rankRequesters[rank] = req
                            onDispose { if (rankRequesters[rank] === req) rankRequesters.remove(rank) }
                        }
                        TopThreeBreakoutCard(
                            rank = rank,
                            app = app,
                            board = board,
                            state = states[app.id],
                            cardModifier = Modifier.focusRequester(req).chartCardDpad(rank),
                            modifier = Modifier.weight(1f).height(214.dp),
                        )
                    }
                    repeat(3 - top3.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // ---- Rows 2–3: TOP 4 – 9 — Enlarged single-digit breakout cards (178dp) keeping total height ~630dp
        if (mid6.isNotEmpty()) {
            mid6.chunked(3).forEachIndexed { rowIdx, triplet ->
                item("charts_mid_${board.id}_$rowIdx") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 120.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(26.dp),
                    ) {
                        triplet.forEachIndexed { colIdx, app ->
                            val rank = 4 + rowIdx * 3 + colIdx
                            val req = remember(board.id, rank) { FocusRequester() }
                            DisposableEffect(board.id, rank) {
                                rankRequesters[rank] = req
                                onDispose { if (rankRequesters[rank] === req) rankRequesters.remove(rank) }
                            }
                            BreakoutRankCard(
                                rank = rank,
                                app = app,
                                board = board,
                                accent = accentAnim,
                                state = states[app.id],
                                cardModifier = Modifier.focusRequester(req).chartCardDpad(rank),
                                modifier = Modifier.weight(1f).height(178.dp),
                            )
                        }
                        repeat(3 - triplet.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        // ---- TOP 10 – 30: Ranked 4-Up Apple TV Tile Grid
        if (rest.isNotEmpty()) {
            item("charts_rest_title") {
                Column(Modifier.fillMaxWidth().padding(top = 42.dp, bottom = 4.dp)) {
                    SectionTitle(stringResource(R.string.chart_more_ranked), "TOP 10 – ${9 + rest.size}")
                }
            }
            rest.chunked(4).forEachIndexed { r, rowApps ->
                item("charts_rest_${board.id}_$r") {
                    val ossBadge = stringResource(R.string.badge_opensource)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer()
                            .padding(start = 120.dp, top = 24.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(48.dp),
                    ) {
                        rowApps.forEachIndexed { c, a ->
                            val rank = 10 + r * 4 + c
                            val req = remember(board.id, rank) { FocusRequester() }
                            DisposableEffect(board.id, rank) {
                                rankRequesters[rank] = req
                                onDispose { if (rankRequesters[rank] === req) rankRequesters.remove(rank) }
                            }
                            val dlTotal = stats[a.id]?.total ?: 0L
                            val caption = when {
                                board.isGitHubBoard && dlTotal > 0L -> "★ ${formatStars(a.stars)} · ↓ ${formatDownloads(dlTotal)}"
                                board.isGitHubBoard -> "★ ${formatStars(a.stars)} · ${a.subCategoryLabel}"
                                dlTotal > 0L -> stringResource(R.string.chart_downloaded_caption, a.subCategoryLabel, formatDownloads(dlTotal))
                                else -> "${a.subCategoryLabel} · ${a.subtitle.take(10)}"
                            }
                            AppTile(
                                a,
                                "chart/${board.id}/$rank/${a.id}",
                                width = 384.dp,
                                caption = caption,
                                rank = rank,
                                tag = if (a.isGitHub) ossBadge else a.primaryBadge,
                                badge = (states[a.id] as? InstallState.Installed)?.update == true,
                                modifier = Modifier.focusRequester(req).chartCardDpad(rank),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartBoardSelector(
    boards: List<ChartBoard>,
    selectedIdx: Int,
    requesters: List<FocusRequester>,
    onSelect: (Int) -> Unit,
    onDownToFirst: () -> Boolean,
) {
    val entry = LocalEntryFocus.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 120.dp, vertical = 6.dp)
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection != FocusDirection.Enter) {
                        runCatching { requesters[selectedIdx].requestFocus() }
                    }
                }
            }
            .focusGroup()
            .onPreviewKeyEvent { e ->
                e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && onDownToFirst()
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        boards.forEachIndexed { idx, b ->
            val pillMod = Modifier
                .focusRequester(requesters[idx])
                .then(if (idx == selectedIdx) Modifier.focusRequester(entry) else Modifier)
                .focusProperties {
                    left = if (idx == 0) FocusRequester.Cancel else requesters[idx - 1]
                    right = if (idx == boards.lastIndex) FocusRequester.Cancel else requesters[idx + 1]
                }
            PillButton(
                stringResource(b.labelRes),
                modifier = pillMod,
                height = 50.dp,
                selected = idx == selectedIdx,
                onFocus = { if (it) onSelect(idx) },
                onClick = { onSelect(idx) },
            )
        }
    }
}

/** Delicate glassmorphic category capsule anchored in the top-right corner of every Zone 1 card. */
@Composable
private fun CategoryTagPill(
    label: String,
    tint: Color,
    focused: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = if (focused) 0.14f else 0.085f))
            .border(
                width = 0.8.dp,
                color = tint.copy(alpha = if (focused) 0.34f else 0.18f),
                shape = RoundedCornerShape(50),
            )
            .padding(horizontal = 11.dp, vertical = 4.dp),
    ) {
        Txt(label, ts(12, 600, tint.copy(alpha = if (focused) 0.96f else 0.80f), tracking = 0.02f), maxLines = 1)
    }
}

@Composable
private fun TopThreeBreakoutCard(
    rank: Int,
    app: AppEntry,
    board: ChartBoard,
    state: InstallState?,
    cardModifier: Modifier,
    modifier: Modifier,
) {
    val nav = LocalNav.current
    val dlTotal = LocalStats.current[app.id]?.total ?: 0L
    var focused by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "top3Lift")
    val numColors = when (rank) {
        1 -> NUM_GOLD
        2 -> NUM_SILVER
        else -> NUM_BRONZE
    }
    val tagTint = numColors[1]
    val installed = state is InstallState.Installed
    val focusKey = "chart/${board.id}/top$rank/${app.id}"

    Box(
        modifier
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer {
                val s = 1f + 0.036f * lift
                scaleX = s
                scaleY = s
                clip = false
            },
    ) {
        LiftCard(
            Modifier
                .fillMaxSize()
                .padding(start = 42.dp, top = 6.dp, bottom = 6.dp)
                .then(cardModifier)
                .returnFocus(focusKey),
            shape = RoundedCornerShape(24.dp),
            focusedScale = 1.0f,
            restElevation = 5.dp,
            focusElevation = 28.dp,
            onFocus = { focused = it; if (it) nav.prefetch(app) },
            onLongClick = { nav.menu(app) },
            onClick = { nav.openApp(app, focusKey) },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (focused) Palette.cardFocused else Palette.cardSolid)
                    .background(
                        Brush.horizontalGradient(
                            0f to numColors.first().copy(alpha = if (focused) 0.14f else 0.07f),
                            0.46f to Color.Transparent,
                        ),
                    )
                    .border(
                        width = if (focused) 1.4.dp else 1.dp,
                        color = if (focused) numColors[1].copy(alpha = 0.52f) else Palette.hairline,
                        shape = RoundedCornerShape(24.dp),
                    ),
            ) {
                // Top-right category tag pill
                CategoryTagPill(
                    label = app.subCategoryLabel,
                    tint = tagTint,
                    focused = focused,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 14.dp, end = 16.dp),
                )

                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 58.dp, end = 22.dp, top = 22.dp, bottom = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    // Enlarged Apple TV 16:10 Tile (210 x 131dp)
                    Box(
                        Modifier
                            .width(210.dp)
                            .height(131.dp)
                            .graphicsLayer {
                                shadowElevation = if (Perf.lite) 0f else 14.dp.toPx()
                                shape = RoundedCornerShape(15.dp)
                                clip = true
                            },
                    ) {
                        AppTileArtwork(app, Modifier.fillMaxSize())
                    }

                    // Re-arranged editorial text block (cleared gracefully below top-right tag)
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(top = 18.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Txt(app.name, ts(27, 700, Palette.text, tracking = -0.025f), maxLines = 1)
                        Txt(
                            app.subtitle.ifBlank { app.description.take(24) },
                            ts(15, 400, Palette.secondary, lineHeight = 22.sp),
                            Modifier.padding(top = 8.dp),
                            maxLines = 2,
                        )
                        if (board.isGitHubBoard || installed || dlTotal > 0L) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (installed) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF16A34A)))
                                    Txt(stringResource(R.string.badge_installed), ts(13, 600, Color(0xFF15803D)), maxLines = 1)
                                }
                                if (dlTotal > 0L) {
                                    Txt("↓ ${formatDownloads(dlTotal)}", ts(13, 600, Palette.secondary), maxLines = 1)
                                }
                                if (board.isGitHubBoard) {
                                    Txt("★ ${formatStars(app.stars)}", ts(13, 600, tagTint), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Giant 3D Breakout Numeral ("1" / "2" / "3") breaking past left & bottom card edges
        BasicText(
            rank.toString(),
            Modifier
                .align(Alignment.BottomStart)
                .wrapContentSize(Alignment.BottomStart, unbounded = true)
                .offset(x = (-6).dp, y = 20.dp)
                .zIndex(2f),
            style = ts(186, 700, tracking = -0.07f).copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Black,
                brush = Brush.verticalGradient(numColors),
                shadow = if (Perf.lite) null else Shadow(
                    color = Color(0x38000000),
                    offset = Offset(2f, 10f),
                    blurRadius = 22f,
                ),
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        )
    }
}

@Composable
private fun BreakoutRankCard(
    rank: Int,
    app: AppEntry,
    board: ChartBoard,
    accent: Color,
    state: InstallState?,
    cardModifier: Modifier,
    modifier: Modifier,
) {
    val nav = LocalNav.current
    val dlTotal = LocalStats.current[app.id]?.total ?: 0L
    var focused by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "rankLift")
    val numTop by animateColorAsState(if (focused) accent else Color(0xFFA0A6B4), tween(220), label = "nt")
    val numBot by animateColorAsState(if (focused) accent.copy(alpha = 0.72f) else Color(0xFF6B7280), tween(220), label = "nb")
    val tagTint by animateColorAsState(if (focused) accent else Color(0xFF64748B), tween(220), label = "tt")
    val installed = state is InstallState.Installed
    val focusKey = "chart/${board.id}/rank$rank/${app.id}"

    Box(
        modifier
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer {
                val s = 1f + 0.036f * lift
                scaleX = s
                scaleY = s
                clip = false
            },
    ) {
        LiftCard(
            Modifier
                .fillMaxSize()
                .padding(start = 38.dp, top = 5.dp, bottom = 5.dp)
                .then(cardModifier)
                .returnFocus(focusKey),
            shape = RoundedCornerShape(22.dp),
            focusedScale = 1.0f,
            restElevation = 4.dp,
            focusElevation = 24.dp,
            onFocus = { focused = it; if (it) nav.prefetch(app) },
            onLongClick = { nav.menu(app) },
            onClick = { nav.openApp(app, focusKey) },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (focused) Palette.cardFocused else Palette.cardSolid)
                    .border(
                        width = if (focused) 1.3.dp else 1.dp,
                        color = if (focused) accent.copy(alpha = 0.45f) else Palette.hairline,
                        shape = RoundedCornerShape(22.dp),
                    ),
            ) {
                // Top-right category tag pill
                CategoryTagPill(
                    label = app.subCategoryLabel,
                    tint = tagTint,
                    focused = focused,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 15.dp),
                )

                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 52.dp, end = 20.dp, top = 18.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // Enlarged Apple TV 16:10 Tile (180 x 112dp)
                    Box(
                        Modifier
                            .width(180.dp)
                            .height(112.dp)
                            .graphicsLayer {
                                shadowElevation = if (Perf.lite) 0f else 10.dp.toPx()
                                shape = RoundedCornerShape(14.dp)
                                clip = true
                            },
                    ) {
                        AppTileArtwork(app, Modifier.fillMaxSize())
                    }

                    // Re-arranged editorial text block (cleared gracefully below top-right tag)
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(top = 16.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Txt(app.name, ts(24, 600, Palette.text, tracking = -0.02f), maxLines = 1)
                        Txt(
                            app.subtitle.ifBlank { app.description.take(22) },
                            ts(14, 400, Palette.secondary, lineHeight = 20.sp),
                            Modifier.padding(top = 6.dp),
                            maxLines = 2,
                        )
                        if (board.isGitHubBoard || installed || dlTotal > 0L) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (installed) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF16A34A)))
                                    Txt(stringResource(R.string.badge_installed), ts(12, 600, Color(0xFF15803D)), maxLines = 1)
                                }
                                if (dlTotal > 0L) {
                                    Txt("↓ ${formatDownloads(dlTotal)}", ts(12, 600, Palette.secondary), maxLines = 1)
                                }
                                if (board.isGitHubBoard) {
                                    Txt("★ ${formatStars(app.stars)}", ts(12, 600, tagTint), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Single-digit Sculptural Breakout Numeral (4..9) breaking cleanly past left & bottom card edges
        BasicText(
            rank.toString(),
            Modifier
                .align(Alignment.BottomStart)
                .wrapContentSize(Alignment.BottomStart, unbounded = true)
                .offset(x = (-4).dp, y = 16.dp)
                .zIndex(2f),
            style = ts(148, 700, tracking = -0.07f).copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Black,
                brush = Brush.verticalGradient(listOf(numTop, numBot)),
                shadow = if (Perf.lite) null else Shadow(
                    color = Color(0x28000000),
                    offset = Offset(1f, 7f),
                    blurRadius = 16f,
                ),
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        )
    }
}

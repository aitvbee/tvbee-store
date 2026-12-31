@file:OptIn(ExperimentalFoundationApi::class)

package com.xingxuan.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xingxuan.tv.R
import com.xingxuan.tv.data.Abi
import com.xingxuan.tv.data.AppDownloadStats
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.data.formatDownloads
import com.xingxuan.tv.data.formatSize
import com.xingxuan.tv.data.formatSpeed
import com.xingxuan.tv.data.formatStars
import com.xingxuan.tv.install.InstallState
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private fun lh(v: Int) = TextUnit(v.toFloat(), TextUnitType.Sp)

/** Lazy items may be absent, precomposed or already detached when a remote key arrives. */
private class DetailTarget {
    private val requester = FocusRequester()
    private var coordinates: LayoutCoordinates? = null
    val placed get() = coordinates?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 }
    val modifier = Modifier.focusRequester(requester).onPlaced { coordinates = it }

    fun focus() = placed?.boundsInRoot()?.isEmpty == false && requester.tryFocus()

    fun action(previous: DetailTarget?, next: DetailTarget?) = modifier
        .focusProperties {
            up = FocusRequester.Cancel
            down = FocusRequester.Cancel
            if (previous == null) left = FocusRequester.Cancel
            if (next == null) right = FocusRequester.Cancel
        }
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionLeft -> previous?.focus()
                Key.DirectionRight -> next?.focus()
                else -> return@onPreviewKeyEvent false
            }
            // At either end the unchanged owner gets the host's normal edge bounce.
            true
        }
}

@Composable
fun DetailScreen(app: AppEntry, catalog: Catalog, states: Map<String, InstallState>) {
    val nav = LocalNav.current
    val state = states[app.id]
    val list = rememberLazyListState()
    val get = remember { DetailTarget() }
    val uninstall = remember { DetailTarget() }.takeIf { state is InstallState.Installed }
    val repo = remember { DetailTarget() }.takeIf { app.isGitHub && app.repoUrl.isNotBlank() }
    val more = remember { DetailTarget() }.takeIf { app.description.isNotBlank() || app.repoDescription.isNotBlank() }
    val previews = rememberLazyListState()
    val hasShots = app.screenshots.isNotEmpty()
    // "Full notes" remains available even when the release has no notes.
    val below = remember(hasShots) { DetailTarget() }
    var textDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    val hero = remember(app, catalog) { detailHero(catalog, app) }
    val ambient = remember(app) { detailAmbient(app) }
    val asset = remember(app) { Abi.pick(app.release.assets) }
    val similar = remember(app, catalog) {
        catalog.apps.filter { it.id != app.id && (it.subCategory == app.subCategory || it.category == app.category) }
            .sortedWith(
                compareByDescending<AppEntry> { it.subCategory == app.subCategory }
                    .thenBy { it.tier }
                    .thenByDescending { it.popularity }
                    .thenByDescending { it.stars }
            ).take(8)
    }

    Box(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val keep = remember(density) { with(density) { KeepVisibleBringIntoView(110.dp.toPx(), 150.dp.toPx()) } }
        PageColumn(list, top = 0, spec = keep) {
            item("header") {
                val scope = rememberCoroutineScope()
                val frame = LocalFocusFrame.current
                val bounce = LocalEdgeBounce.current
                var pending by remember { mutableStateOf<Job?>(null) }
                val active = LocalPageActive.current
                DisposableEffect(active, below) { onDispose { pending?.cancel() } }
                fun down() {
                    if (!active || list.layoutInfo.totalItemsCount <= 1) return
                    if (pending?.isActive == true) { bounce?.suppress(); return }
                    val source = frame?.focused ?: return
                    val section = if (hasShots) "shots" else "about"
                    fun stillHere() = frame.focused === source && frame.dialogs == 0
                    fun inList() = list.layoutInfo.visibleItemsInfo.any { it.key == section }
                    if ((!hasShots || !previews.canScrollBackward) && inList() && below.focus()) return
                    bounce?.suppress()
                    pending = scope.launch {
                        try {
                            // Scroll only if the next item or its control is outside the viewport.
                            if (!inList()) {
                                val header = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "header" } ?: return@launch
                                val delta = header.offset + header.size - list.layoutInfo.viewportEndOffset
                                list.animateScrollBy(delta.coerceAtLeast(0) + with(density) { 64.dp.toPx() }, tween(90))
                                withFrameNanos { }
                            }
                            if (!stillHere() || !inList()) return@launch
                            if (hasShots && previews.canScrollBackward) {
                                previews.scrollToItem(0)
                                withFrameNanos { }
                            }
                            if (!stillHere()) return@launch
                            val target = below.placed ?: return@launch
                            val distance = target.positionInRoot().y + target.size.height - (list.layoutInfo.viewportEndOffset - keep.bottomPx)
                            if (distance > 0f) list.animateScrollBy(distance, tween(220, easing = FastOutSlowInEasing))
                            withFrameNanos { }
                            if (stillHere() && inList()) below.focus()
                        } finally {
                            // An unavailable target is a genuine edge. A reversal or disposal is not.
                            if (isActive && stillHere()) bounce?.focused?.bump(scope, Offset(0f, 1f))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1050.dp)) {
                    // Artwork band that scrolls with the page and fades into the light background.
                    Box(Modifier.fillMaxWidth().height(HERO_H.dp)) {
                        // The app's own colour always lies underneath: while a screenshot is still loading the band
                        // is tinted (not a blank light area that the image then darkens — the "flash").
                        val c = parseColor(app.color)
                        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c.copy(alpha = 0.55f), c.copy(alpha = 0.18f)))))
                        // Bundled blurred backdrop from the app's own tile: every app has one, it loads from the
                        // APK in a frame, and it stays visible when the network picture is slow or unreachable.
                        if (ambient != null) {
                            AsyncImage(rememberSizedRequest(ambient, HERO_W, HERO_H), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        if (hero != null) {
                            AsyncImage(rememberSizedRequest(hero, HERO_W, HERO_H), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        // Fade into the page early enough that the dark title and description (from ~300dp down)
                        // sit on a mostly light veil even over dark screenshots.
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                            0.3f to Color.Transparent, 0.56f to Palette.bg.copy(alpha = 0.72f),
                            0.8f to Palette.bg.copy(alpha = 0.93f), 0.94f to Palette.bg,
                        )))
                    }
                    // Coming back up into the top row (from 预览 or anything below) always lands on 获取/更新/打开,
                    // not on whichever button happens to be nearest; moves inside the row are unaffected.
                    Row(
                        Modifier.padding(start = 120.dp, end = 120.dp, top = 300.dp).fillMaxWidth()
                            .onFocusChanged { if (!it.hasFocus) pending?.cancel() }
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                if (e.key == Key.DirectionDown) { down(); true }
                                else { pending?.cancel(); false }
                            }
                            .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Up) get.focus() } }
                            .focusGroup(),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom,
                    ) {
                        Column(Modifier.width(980.dp)) {
                            AppTileArtwork(
                                app,
                                Modifier.width(DETAIL_TILE_W.dp).height(DETAIL_TILE_H.dp).graphicsLayer {
                                    shadowElevation = 22.dp.toPx(); shape = RoundedCornerShape(18.dp); clip = true
                                },
                            )
                            Txt(app.name, ts(76, 600, tracking = -0.02f), Modifier.padding(top = 30.dp), maxLines = 1)
                            val metaLine = buildString {
                                app.primaryBadge?.let { append("$it · ") }
                                if (app.owner.isNotBlank()) append("${app.owner} · ")
                                append(app.subtitle)
                            }
                            Txt(metaLine, ts(28, 400, Palette.secondary), Modifier.padding(top = 10.dp), maxLines = 1)
                            Row(Modifier.padding(top = 36.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                                GetButton(state, get.action(null, uninstall ?: repo ?: more).focusRequester(LocalEntryFocus.current)) { nav.primary(app) }
                                if (uninstall != null) {
                                    PillButton(stringResource(R.string.action_uninstall), uninstall.action(get, repo ?: more)) { nav.uninstall(app) }
                                }
                                if (repo != null) {
                                    PillButton(stringResource(R.string.action_source_repo), repo.action(uninstall ?: get, more)) { nav.showQr(app.name, app.repoUrl) }
                                }
                            }
                            DetailStatusRibbon(app, state, asset, Modifier.padding(top = 18.dp).height(34.dp))
                        }
                        Column(Modifier.width(600.dp).padding(bottom = 48.dp)) {
                            Txt(app.description, ts(27, 400, Palette.body, lineHeight = lh(43)), maxLines = 5)
                            if (more != null) Box(Modifier.padding(top = 12.dp)) {
                                PillButton(stringResource(R.string.action_more), more.action(repo ?: get, null), height = 52.dp) { textDialog = app.name to (app.description + "\n\n" + app.repoDescription).trim() }
                            }
                        }
                    }
                    InfoStrip(app, asset, Modifier.align(Alignment.BottomStart))
                }
            }
            if (hasShots) {
                item("shots") {
                    Shelf(stringResource(R.string.detail_preview), topGap = 20.dp, state = previews, restoreFocus = false) {
                        itemsIndexed(app.screenshots) { index, url ->
                            val entry = if (index == 0) below.modifier else Modifier
                            LiftCard(entry.width(800.dp).height(450.dp), RoundedCornerShape(18.dp), cornerRadius = 18.dp, focusedScale = 1.06f, onClick = {}) {
                                AsyncImage(url, null, Modifier.fillMaxSize().background(Palette.placeholder), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }
            item("about") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 120.dp).padding(top = 30.dp),
                    horizontalArrangement = Arrangement.spacedBy(120.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(stringResource(R.string.detail_about), ts(34, 600))
                        Txt(app.description, ts(26, 400, Palette.body, lineHeight = lh(43)), Modifier.padding(top = 20.dp))
                        if (app.repoDescription.isNotBlank()) {
                            Txt(app.repoDescription, ts(22, 400, Palette.tertiary, lineHeight = lh(34)), Modifier.padding(top = 14.dp), maxLines = 3)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Txt(stringResource(R.string.detail_whats_new), ts(34, 600))
                            Spacer(Modifier.weight(1f))
                            Txt("${app.release.tag.take(24)} · ${dateZh(app.release.publishedAt)}", ts(22, 400, Palette.tertiary))
                        }
                        val notes = app.release.notes.ifEmpty { listOf(stringResource(R.string.detail_no_notes)) }
                        notes.take(5).forEach { line ->
                            Row(Modifier.padding(top = 12.dp)) {
                                Txt("•", ts(26, 400, Palette.secondary), Modifier.width(26.dp))
                                Txt(line, ts(26, 400, Palette.body, lineHeight = lh(38)), maxLines = 2)
                            }
                        }
                        Box(Modifier.padding(top = 18.dp)) {
                            PillButton(stringResource(R.string.detail_full_notes), if (hasShots) Modifier else below.modifier, height = 52.dp) { textDialog = "${app.name} ${app.release.tag}" to notes.joinToString("\n") { "• $it" } }
                        }
                    }
                }
            }
            item("supports") { Supports(app) }
            item("info") { InfoGrid(app, asset) }
            if (similar.isNotEmpty()) {
                item("similar") {
                    Column(Modifier.padding(top = 50.dp)) {
                        Shelf(stringResource(R.string.detail_similar)) { items(similar, key = { it.id }) { AppTile(it, "similar/${app.id}/${it.id}") } }
                    }
                }
            }
        }
    }

    textDialog?.let { (title, body) ->
        DialogPanel({ textDialog = null }) { ok, close ->
            Column(Modifier.width(1100.dp)) {
                Txt(title, ts(38, 600))
                Txt(body, ts(26, 400, Palette.body, lineHeight = lh(42)), Modifier.padding(top = 22.dp, bottom = 36.dp), maxLines = 16)
                PillButton(stringResource(R.string.action_ok), Modifier.focusRequester(ok), minWidth = 220.dp, height = 72.dp) { close { textDialog = null } }
            }
        }
    }
}

private enum class StatusKind { Downloading, Verifying, Installing, Failed, Idle }

/**
 * Refined status telemetry line directly under the detail action row: live pulsing indicator,
 * tabular download bytes + honey-amber speed readout, Starlight Indigo verification cue,
 * and clear error tinting — all within a fixed 34dp slot so the header never shifts.
 */
@Composable
private fun DetailStatusRibbon(
    app: AppEntry,
    state: InstallState?,
    asset: com.xingxuan.tv.data.ApkAsset?,
    modifier: Modifier = Modifier,
) {
    val kind = when (state) {
        is InstallState.Downloading -> StatusKind.Downloading
        InstallState.Verifying -> StatusKind.Verifying
        InstallState.Installing -> StatusKind.Installing
        is InstallState.Failed -> StatusKind.Failed
        else -> StatusKind.Idle
    }
    var lastDl by remember { mutableStateOf<InstallState.Downloading?>(null) }
    if (state is InstallState.Downloading) lastDl = state
    var lastFail by remember { mutableStateOf<String?>(null) }
    if (state is InstallState.Failed) lastFail = state.message

    val tnum = remember { ts(22, 500, Palette.text.copy(alpha = 0.80f)).copy(fontFeatureSettings = "tnum") }
    val speedStyle = remember { ts(22, 600, Color(0xFFB57200)).copy(fontFeatureSettings = "tnum") }

    AnimatedContent(
        targetState = kind,
        modifier = modifier,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
        contentAlignment = Alignment.CenterStart,
        label = "detailStatus",
    ) { k ->
        when (k) {
            StatusKind.Downloading -> {
                val dl = (state as? InstallState.Downloading) ?: lastDl
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LivePulseDot(Palette.honey)
                    when {
                        dl == null || dl.bytes == 0L -> {
                            Txt(stringResource(R.string.detail_connecting), ts(22, 500, Palette.text.copy(alpha = 0.78f)), maxLines = 1)
                        }
                        dl.total > 0L -> {
                            Txt("${formatSize(dl.bytes)} / ${formatSize(dl.total)}", tnum, maxLines = 1)
                        }
                        else -> {
                            Txt(stringResource(R.string.detail_downloaded_bytes, formatSize(dl.bytes)), tnum, maxLines = 1)
                        }
                    }
                    val speed = formatSpeed(dl?.bytesPerSec ?: 0L)
                    if (speed.isNotEmpty()) {
                        Txt("·", ts(22, 400, Palette.tertiary), maxLines = 1)
                        Txt(speed, speedStyle, maxLines = 1)
                    }
                    Txt("·", ts(22, 400, Palette.tertiary), maxLines = 1)
                    Txt(stringResource(R.string.detail_press_ok_cancel), ts(21, 400, Palette.tertiary), maxLines = 1)
                }
            }

            StatusKind.Verifying -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BrandSparkle(Palette.indigo, size = 16.dp)
                    Txt(stringResource(R.string.detail_verifying), ts(22, 500, Color(0xFF3730A3)), maxLines = 1)
                }
            }

            StatusKind.Installing -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LivePulseDot(Palette.honey)
                    Txt(
                        stringResource(R.string.detail_install_hint),
                        ts(22, 500, Palette.text.copy(alpha = 0.80f)),
                        maxLines = 1,
                    )
                }
            }

            StatusKind.Failed -> {
                val msg = (state as? InstallState.Failed)?.message ?: lastFail ?: stringResource(R.string.install_failed)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFD9383A)))
                    Txt(msg, ts(22, 500, Color(0xFFC23030)), maxLines = 1)
                }
            }

            StatusKind.Idle -> {
                Box(contentAlignment = Alignment.CenterStart) {
                    Txt(statusLine(app, state, asset), ts(22, 400, Palette.secondary), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LivePulseDot(color: Color) {
    val alpha = if (Perf.lite) {
        remember { mutableStateOf(1f) }
    } else {
        rememberInfiniteTransition(label = "dot").animateFloat(
            initialValue = 0.38f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "a",
        )
    }
    Box(
        Modifier
            .size(9.dp)
            .graphicsLayer { this.alpha = alpha.value }
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun statusLine(app: AppEntry, state: InstallState?, asset: com.xingxuan.tv.data.ApkAsset?): String = when (state) {
    is InstallState.Incompatible -> state.reason
    is InstallState.Installed -> if (state.update) {
        stringResource(R.string.detail_installed_update, state.versionName.take(20), app.release.tag.take(20))
    } else {
        stringResource(R.string.detail_installed_ver, state.versionName.take(24))
    }
    else -> asset?.let {
        if (app.isGitHub) {
            val isStoreMirror = com.xingxuan.tv.data.StoreEndpoints.isManagedStoreUrl(it.url)
            val from = if (isStoreMirror) stringResource(R.string.detail_mirror_source) else stringResource(R.string.detail_github_source)
            "$from · ${it.name.take(40)}"
        } else {
            "${stringResource(R.string.detail_web_source)} · ${app.release.tag}${if (it.size > 0L) " · ${formatSize(it.size)}" else ""}"
        }
    } ?: ""
}

@Composable
private fun InfoStrip(app: AppEntry, asset: com.xingxuan.tv.data.ApkAsset?, modifier: Modifier) {
    val stats = LocalStats.current[app.id] ?: AppDownloadStats()
    val dlNote = if (stats.recent7d > 0L) stringResource(R.string.info_recent_7d, formatDownloads(stats.recent7d)) else stringResource(R.string.info_total_downloads)
    val sizeText = asset?.takeIf { it.size > 0L }?.let { formatSize(it.size).substringBefore(" ") } ?: "—"
    val sizeUnit = if (asset == null) stringResource(R.string.info_device_unsupported) else if (asset.size > 0L) "MB" else stringResource(R.string.info_size_on_download)
    val cells = if (app.isGitHub) {
        listOf(
            Triple(stringResource(R.string.info_downloads), formatDownloads(stats.total), dlNote),
            Triple(stringResource(R.string.info_github_stars), formatStars(app.stars), stringResource(R.string.info_opensource_stars)),
            Triple(stringResource(R.string.info_version), app.release.tag.removePrefix("v").take(12), timeAgo(app.release.publishedAt)),
            Triple(stringResource(R.string.info_size), sizeText, sizeUnit),
            Triple(stringResource(R.string.info_category), app.subCategoryLabel, app.categoryLabel),
            licenseCell(app.license),
        )
    } else {
        listOf(
            Triple(stringResource(R.string.info_downloads), formatDownloads(stats.total), dlNote),
            Triple(stringResource(R.string.info_version), app.release.tag.removePrefix("v").take(12), timeAgo(app.release.publishedAt)),
            Triple(stringResource(R.string.info_size), sizeText, sizeUnit),
            Triple(stringResource(R.string.info_category), app.subCategoryLabel, app.categoryLabel),
            Triple(stringResource(R.string.info_language), app.language.ifBlank { stringResource(R.string.info_lang_default) }, stringResource(R.string.info_lang_note)),
            Triple(
                stringResource(R.string.info_compat),
                if (app.tvReady == false) stringResource(R.string.info_compat_bigscreen) else stringResource(R.string.info_compat_tv),
                stringResource(R.string.info_compat_note),
            ),
        )
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 120.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.separator))
        Row(Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 10.dp)) {
            cells.forEachIndexed { i, (label, value, note) ->
                if (i > 0) Box(Modifier.width(1.dp).height(110.dp).background(Palette.hairline))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Txt(label, ts(20, 400, Palette.tertiary))
                    Txt(value, ts(34, 600), Modifier.padding(top = 8.dp), maxLines = 1)
                    Txt(note, ts(20, 400, Palette.tertiary), Modifier.padding(top = 4.dp), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun licenseCell(spdx: String): Triple<String, String, String> {
    val label = stringResource(R.string.info_license)
    return when {
        spdx.isBlank() -> Triple(label, "—", stringResource(R.string.info_license_undeclared))
        spdx == "NOASSERTION" || spdx == "NONE" -> Triple(label, stringResource(R.string.info_license_other), stringResource(R.string.info_license_see_repo))
        spdx.contains("-") -> Triple(label, spdx.substringBefore("-"), spdx.substringAfter("-"))
        else -> Triple(label, spdx, stringResource(R.string.info_license_oss))
    }
}

@Composable
private fun Supports(app: AppEntry) {
    val supportMap = mapOf(
        "gamepad" to (stringResource(R.string.support_gamepad_title) to stringResource(R.string.support_gamepad_desc)),
        "remote" to (stringResource(R.string.support_remote_title) to stringResource(R.string.support_remote_desc)),
        "keyboard" to (stringResource(R.string.support_keyboard_title) to stringResource(R.string.support_keyboard_desc)),
        "voice" to (stringResource(R.string.support_voice_title) to stringResource(R.string.support_voice_desc)),
    )
    val items = app.supports.mapNotNull { supportMap[it] }.toMutableList()
    if (app.tvReady == false) items += stringResource(R.string.support_no_tv_icon_title) to stringResource(R.string.support_no_tv_icon_desc)
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 120.dp).padding(top = 60.dp)) {
        Txt(stringResource(R.string.support_section), ts(34, 600))
        Row(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            items.take(4).forEach { (title, desc) ->
                SoftCard(Modifier.weight(1f).height(150.dp)) {
                    Column(Modifier.padding(horizontal = 32.dp, vertical = 30.dp)) {
                        Txt(title, ts(28, 600))
                        Txt(desc, ts(22, 400, Palette.secondary), Modifier.padding(top = 8.dp), maxLines = 2)
                    }
                }
            }
            repeat((3 - items.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun InfoGrid(app: AppEntry, asset: com.xingxuan.tv.data.ApkAsset?) {
    val rows = if (app.isGitHub) {
        listOf(
            stringResource(R.string.info_repo) to app.repo,
            stringResource(R.string.info_package) to (app.packageName ?: "—"),
            stringResource(R.string.info_forks_issues) to stringResource(R.string.info_forks_issues_val, formatStars(app.forks), app.openIssues),
            stringResource(R.string.info_last_commit) to timeAgo(app.pushedAt),
            stringResource(R.string.info_apk) to (asset?.let { "${it.name} · ${formatSize(it.size)}" } ?: stringResource(R.string.info_no_compatible_apk)),
            stringResource(R.string.info_integrity) to if (asset?.sha256?.isNotEmpty() == true) stringResource(R.string.info_integrity_sha256) else stringResource(R.string.info_integrity_none),
            stringResource(R.string.info_channel) to if (app.release.prerelease) stringResource(R.string.info_channel_pre) else stringResource(R.string.info_channel_stable),
            stringResource(R.string.info_dev_lang) to app.language.ifBlank { "—" },
            stringResource(R.string.info_min_sdk) to (app.minSdk?.let { "Android API $it" } ?: "—"),
        )
    } else {
        listOf(
            stringResource(R.string.info_source) to stringResource(R.string.detail_web_source),
            stringResource(R.string.info_category_path) to "${app.categoryLabel} · ${app.subCategoryLabel}",
            stringResource(R.string.info_package) to (app.packageName ?: stringResource(R.string.info_package_auto)),
            stringResource(R.string.info_updated_at) to dateZh(app.release.publishedAt),
            stringResource(R.string.info_apk) to (asset?.let { "${it.name} · ${formatSize(it.size)}" } ?: stringResource(R.string.info_no_compatible_apk)),
            stringResource(R.string.info_app_version) to app.release.tag,
            stringResource(R.string.info_min_sdk) to (app.minSdk?.let { "Android API $it" } ?: "Android 5.0+"),
            stringResource(R.string.info_install_method) to stringResource(R.string.info_install_method_val),
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 120.dp).padding(top = 70.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.separator))
        Txt(stringResource(R.string.info_grid_title), ts(34, 600), Modifier.padding(top = 30.dp))
        rows.chunked(4).forEach { chunk ->
            Row(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                chunk.forEach { (k, v) ->
                    Column(Modifier.weight(1f)) {
                        Txt(k, ts(20, 400, Palette.tertiary))
                        Txt(v, ts(24, 400), Modifier.padding(top = 8.dp), maxLines = 2)
                    }
                }
            }
        }
    }
}

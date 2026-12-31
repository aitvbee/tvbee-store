package com.xingxuan.tv.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.xingxuan.tv.R
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.data.formatStars
import com.xingxuan.tv.install.InstallState
import kotlinx.coroutines.delay

private val aliases = mapOf(
    "video" to "player video media 播放器 影音 yingyin",
    "game" to "game emulator 游戏 模拟器 retro youxi",
    "tool" to "tool 工具 gongju",
    "launcher" to "launcher home 桌面 主屏 启动器 zhuomian",
    "screensaver" to "screensaver 屏保 wallpaper pingbao",
    "family" to "family kids study life 家庭 教育 少儿 健身 生活 jiating jiaoyu",
    "smarttube" to "youtube yt",
    "bbll" to "bilibili 哔哩哔哩 b站 blbl",
    "bv" to "bilibili 哔哩哔哩 b站 blbl",
    "s0undtv" to "twitch",
    "smarttwitch" to "twitch",
    "jellyfin" to "emby media server nas",
    "wholphin" to "jellyfin",
    "streamyfin" to "jellyfin",
    "moonlight" to "sunshine gamestream nvidia stream chuanliu",
    "artemis" to "moonlight apollo sunshine stream chuanliu",
    "localsend" to "airdrop send file share 传文件 kuaichuan",
    "tvbro" to "browser web 浏览器 liulanqi",
    "leankeyboard" to "keyboard input ime 输入法 shurufa",
    "matvt" to "mouse cursor 鼠标 shubiao",
    "flicky" to "fdroid store",
    "znds_1220" to "iqiyi aqy aiqiyi 爱奇艺 qyg",
    "znds_2324" to "tencent txsp tengxunshipin 腾讯视频 ystjg",
    "znds_1420" to "youku yk 优酷 km",
    "znds_1613" to "mgtv mangguo 芒果",
    "znds_6289" to "bilibili b站 哔哩哔哩 xds",
)

fun searchApps(catalog: Catalog, q: String): List<AppEntry> {
    val needle = q.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return catalog.apps.filter { a ->
        val haystack = listOf(
            a.name,
            a.pinyin,
            a.id,
            a.repo,
            a.packageName ?: "",
            a.subtitle,
            a.categoryLabel,
            a.subCategoryLabel,
            a.tags.joinToString(" "),
            if (a.isGitHub) "github opensource 开源 社区 星选" else "网络收集",
            aliases[a.category] ?: "",
            aliases[a.id] ?: "",
        ).joinToString(" ").lowercase()
        haystack.contains(needle)
    }.sortedWith(
        compareByDescending<AppEntry> {
            it.name.lowercase().startsWith(needle) || it.pinyin.split(' ').any { p -> p.startsWith(needle) }
        }
            .thenBy { it.tier }
            .thenByDescending { it.popularity }
            .thenByDescending { it.stars }
    )
}

@Composable
fun SearchScreen(catalog: Catalog, states: Map<String, InstallState>, list: LazyListState) {
    val nav = LocalNav.current
    var q by remember { mutableStateOf("") }
    val results = remember(q, catalog) { searchApps(catalog, q) }
    var lastTrackedQuery by remember { mutableStateOf("") }
    LaunchedEffect(q) {
        val trimmed = q.trim()
        if (trimmed.isEmpty()) return@LaunchedEffect
        delay(900)
        if (trimmed != lastTrackedQuery) {
            lastTrackedQuery = trimmed
            nav.analytics.event("search_query", mapOf("keyword" to trimmed, "result_count" to results.size))
        }
    }
    Box(
        Modifier.onPreviewKeyEvent { e ->
            // A Bluetooth / phone-remote keyboard types straight into the query.
            val ch = e.nativeKeyEvent.unicodeChar
            if (e.type == KeyEventType.KeyDown && ch > 0 && (Character.isLetterOrDigit(ch) || ch == ' '.code)) {
                q += ch.toChar().lowercaseChar(); true
            } else false
        },
    ) {
        PageColumn(list, top = 172) {
            item("query") {
                Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (q.isEmpty()) Txt(stringResource(R.string.search_placeholder), ts(54, 500, Palette.tertiary))
                    else Txt(q, ts(64, 600, tracking = -0.01f))
                    Caret()
                }
            }
            item("keyboard") { LinearKeyboard(onKey = { q += it }, onDelete = { q = q.dropLast(1) }, onClear = { q = "" }) }
            item("results-title") {
                Column(Modifier.padding(top = 40.dp)) {
                    if (q.isBlank()) SectionTitle(stringResource(R.string.search_trending_title), stringResource(R.string.search_trending_subtitle))
                    else SectionTitle(
                        stringResource(R.string.search_results_title),
                        if (results.isEmpty()) stringResource(R.string.search_no_results, q) else stringResource(R.string.search_results_count, q, results.size),
                    )
                }
            }
            if (q.isBlank()) {
                item("trending") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 120.dp).padding(top = 30.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        val trends = listOf(
                            stringResource(R.string.trend_iqiyi) to "qyg",
                            stringResource(R.string.trend_tencent) to "txsp",
                            stringResource(R.string.trend_bilibili) to "bilibili",
                            "YouTube" to "youtube",
                            stringResource(R.string.trend_nas) to "nas",
                            stringResource(R.string.trend_cast) to "tp",
                            stringResource(R.string.trend_kids) to "sz",
                            stringResource(R.string.trend_github) to "github",
                        )
                        trends.forEachIndexed { index, (label, query) ->
                            PillButton(label, Modifier.lockRowEdges(index == 0, index == trends.lastIndex), height = 58.dp) { q = query }
                        }
                    }
                }
            } else {
                tileGrid(
                    "search", results, entry = false,
                    caption = {
                        if (it.isGitHub) "GitHub · ★ ${formatStars(it.stars)}"
                        else "${it.subCategoryLabel} · ${it.subtitle.take(10)}"
                    },
                    badge = { (states[it.id] as? InstallState.Installed)?.update == true },
                    onClick = { app, key ->
                        nav.analytics.event(
                            "search_click",
                            mapOf("app_id" to app.id, "keyword" to q.trim(), "source_slot" to "search"),
                        )
                        nav.openApp(app, key)
                    },
                )
            }
        }
    }
}

@Composable
private fun Caret() {
    // Off screen (page kept alive in the background) the endless blink would keep the frame clock running.
    if (!LocalPageActive.current) {
        Box(Modifier.padding(start = 6.dp).width(4.dp).height(62.dp).background(Palette.honey, RoundedCornerShape(2.dp)))
        return
    }
    val t = rememberInfiniteTransition(label = "caret")
    val a = t.animateFloat(
        1f, 1f,
        infiniteRepeatable(keyframes { durationMillis = 1100; 1f at 0; 1f at 500; 0f at 560; 0f at 1040 }, RepeatMode.Restart),
        label = "a",
    )
    // Blink in the layer only: the caret used to re-compose the whole query row every frame.
    Box(Modifier.padding(start = 6.dp).width(4.dp).height(62.dp).graphicsLayer { alpha = a.value }.background(Palette.honey, RoundedCornerShape(2.dp)))
}

@Composable
private fun LinearKeyboard(onKey: (Char) -> Unit, onDelete: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 34.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        val entry = LocalEntryFocus.current
        ('a'..'z').forEach { c -> Key(c.toString(), modifier = if (c == 'a') Modifier.focusRequester(entry).lockRowEdges(first = true) else Modifier) { onKey(c) } }
        Key(stringResource(R.string.key_space), wide = true) { onKey(' ') }
        Key("⌫", wide = true, onClick = onDelete)
        Key(stringResource(R.string.key_clear), wide = true, modifier = Modifier.lockRowEdges(last = true), onClick = onClear)
    }
}

@Composable
private fun Key(label: String, wide: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val p = animateFloatAsState(if (focused) 1f else 0f, tween(200, easing = TvEase), label = "k")
    val bounce = rememberEdgeBounce(travel = 7.dp)
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = 1f + 0.28f * p.value
                scaleX = s; scaleY = s
                translationX = bounce.offset.x
                translationY = bounce.offset.y
                shadowElevation = 14.dp.toPx() * p.value
                shape = RoundedCornerShape(16.dp); clip = true
            }
            .background(if (focused) Color.White else Color.Transparent)
            .tvClickable(
                onFocus = { focused = it }, edgeBounce = bounce,
                frameShape = FocusFrameShape.RoundedRect(16.dp), onClick = onClick,
            )
            .width(if (wide) 112.dp else 56.dp)
            .height(72.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, ts(if (wide) 24 else 34, 500, if (focused) Color.Black else Palette.secondary), maxLines = 1)
    }
}

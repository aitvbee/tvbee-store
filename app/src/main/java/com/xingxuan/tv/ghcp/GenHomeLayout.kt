package com.xingxuan.tv.ghcp

import com.xingxuan.tv.data.AppDownloadStats
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Collection
import com.xingxuan.tv.data.formatDownloads
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * GHCP 1 optional capability `layout` (level 1): TVBee Store's bespoke Obsidian & Honey Editorial Bento.
 *
 * Designed strictly within GenTV's `HomeLayoutModel` bounds (<= 96 nodes, <= 8 depth, <= 24 focusable,
 * <= 16 images, <= 2 scrolls, <= 64 KiB UTF-8):
 * - Standard canvas (>= 640 x 220 dp): 3-column asymmetric editorial gallery:
 *   1. Left Hero Card (updates beacon with giant light numeral + mini app strip, or daily topic poster).
 *   2. Middle Dual Editorial Picks (full-bleed pure app art + crisp frosted badge + native typography).
 *   3. Right Charts Vault (warm obsidian glass panel with ranked TOP 3 + quick-launch pill dock).
 * - Compact canvas (420..639 wide or 160..199 tall): 2-column layout (Hero + TOP 3 Charts) with zero crowding.
 * - Tiny canvas (< 420 wide or < 160 tall): returns null so caller falls back cleanly to `media_grid`/`media_row`.
 */
internal object GenHomeLayout {
    const val LEVEL = 1
    private const val MIN_WIDTH_DP = 420
    private const val MIN_HEIGHT_DP = 160
    private const val COMPACT_WIDTH_DP = 640
    private const val SHORT_HEIGHT_DP = 236
    private const val TWO_COL_HEIGHT_DP = 200
    private const val LARGE_HEIGHT_DP = 310
    private const val MAX_BAND_HEIGHT_DP = 332
    private const val MAX_BAND_WIDTH_DP = 1040

    // Obsidian & Honey Gallery Palette (harmonizes with GenTV wallpapers & TVBee brand identity)
    private const val HONEY = "#FFFFD43B"
    private const val HONEY_SOFT = "#FFFFDF73"
    private const val ESPRESSO = "#FF1A130B"
    private const val PORCELAIN = "#FFFFFDF9"
    private const val LINEN = "#E6F0E9DE"
    private const val SAND_MUTED = "#A6E0D6C6"
    private const val INDIGO_RING = "#FFA5B4FC"
    private const val INDIGO_TEXT = "#FFE0E7FF"
    private const val RANK_1 = "#FFFFD43B"
    private const val RANK_2 = "#FFE2E8F0"
    private const val RANK_3 = "#FFD8A878"

    data class Data(
        val activity: String,
        val updatable: List<AppEntry>,
        val updatesKey: String,
        val topic: Collection?,
        val picks: List<AppEntry>,
        val chartTitle: String,
        val chartApps: List<AppEntry>,
        val hasStoreCharts: Boolean,
        val stats: Map<String, AppDownloadStats>,
        val githubCount: Int,
        val now: Instant,
        val clean: (String) -> String,
        val stars: (Int) -> String,
        val ago: (String, Instant) -> String,
    )

    /**
     * Builds the `layout` JSON object (level 1), or null when the canvas is too small and a fixed
     * template should be used instead.
     */
    fun build(data: Data, widthDp: Int, heightDp: Int): JSONObject? {
        if (widthDp in 1 until MIN_WIDTH_DP || heightDp in 1 until MIN_HEIGHT_DP) return null
        val effectiveW = if (widthDp > 0) widthDp else 1080
        val effectiveH = if (heightDp > 0) heightDp else 340

        val twoCol = effectiveW < COMPACT_WIDTH_DP || effectiveH < TWO_COL_HEIGHT_DP
        val showDock = !twoCol && effectiveH >= SHORT_HEIGHT_DP
        val bandH = effectiveH.coerceAtMost(MAX_BAND_HEIGHT_DP)
        val bandW: Any = if (effectiveW > MAX_BAND_WIDTH_DP) MAX_BAND_WIDTH_DP else "fill"
        val large = !twoCol && bandH >= LARGE_HEIGHT_DP
        val gap = when {
            twoCol -> 12
            large -> 16
            else -> 14
        }

        val usedIds = HashSet<String>(12)
        val columns = JSONArray()
        var initialFocus = ""

        // Column 1: Hero Spotlight (Updates beacon or Daily Curated Topic)
        val hero = if (data.updatable.isNotEmpty()) {
            val id = normalizeId("route-installed")
            buildUpdatesHero(data, id, bandH, large, usedIds).also { initialFocus = id }
        } else if (data.topic != null) {
            val id = normalizeId("topic-${data.topic.id}")
            buildTopicHero(data, data.topic, id, large, usedIds).also { initialFocus = id }
        } else if (data.picks.isNotEmpty()) {
            val lead = data.picks.first()
            val id = normalizeId(lead.id)
            buildAppHero(data, lead, id, large, usedIds).also { initialFocus = id }
        } else null

        if (hero != null) {
            hero.put("weight", if (twoCol) 43 else 33).put("height", "fill")
            columns.put(hero)
        }

        // Column 2 (3-column mode): Dual Editorial Spotlight Cards
        if (!twoCol && data.picks.isNotEmpty()) {
            val pickCards = JSONArray()
            val badges = listOf("编辑精选" to false, "大屏口碑" to true)
            data.picks.take(2).forEachIndexed { idx, app ->
                val nodeId = normalizeId(app.id)
                if (usedIds.add(nodeId)) {
                    val (label, indigoAccent) = badges.getOrElse(idx) { "精选推荐" to false }
                    pickCards.put(buildEditorialPickCard(data, app, nodeId, label, indigoAccent, large))
                }
            }
            if (pickCards.length() > 0) {
                columns.put(
                    node("column")
                        .put("weight", 30)
                        .put("height", "fill")
                        .put("gap", if (large) 14 else 12)
                        .put("children", pickCards),
                )
            }
        }

        // Column 3 (or Column 2 in compact mode): Ranked Charts Vault + Optional Quick Dock
        val chartRows = buildChartRows(data, large, usedIds)
        if (chartRows.length() > 0 || showDock) {
            val rightChildren = JSONArray()
            if (chartRows.length() > 0) {
                rightChildren.put(buildChartsPanel(data, chartRows, compact = !showDock, large = large))
            }
            if (showDock) {
                rightChildren.put(buildQuickDock(data, large, usedIds))
            }
            if (rightChildren.length() > 0) {
                columns.put(
                    node("column")
                        .put("weight", if (twoCol) 57 else 37)
                        .put("height", "fill")
                        .put("gap", if (large) 12 else 10)
                        .put("children", rightChildren),
                )
            }
        }

        if (columns.length() == 0) return null

        val band = node("row")
            .put("width", bandW)
            .put("height", bandH)
            .put("alignX", "center")
            .put("alignY", "center")
            .put("gap", gap)
            .put("children", columns)

        val root = node("box")
            .put("children", list(band))

        return JSONObject()
            .put("level", LEVEL)
            .put("root", root)
            .apply { if (initialFocus.isNotEmpty()) put("initialFocus", initialFocus) }
    }

    // ------------------------------------------------------------------ Column 1: Hero Cards

    private fun buildUpdatesHero(data: Data, nodeId: String, bandH: Int, large: Boolean, usedIds: MutableSet<String>): JSONObject {
        usedIds.add(nodeId)
        val count = data.updatable.size
        val names = data.updatable.take(2).joinToString(" · ") { data.clean(it.name) }
        val desc = if (names.isNotEmpty() && names.length <= 26) "$names 等待升级" else "新版本已同步至 TVBee 市场"
        val compactH = bandH < 230

        val badge = textNode("发现新版本", if (large) 13.0 else 11.5)
            .put("fontWeight", "bold")
            .put("color", ESPRESSO)
            .put("shadow", false)
            .put("background", HONEY)
            .put("radius", 14)
            .put("padding", if (large) edges(13, 5, 13, 5) else edges(10, 4, 10, 4))

        val headerRow = node("row")
            .put("width", "fill")
            .put("alignY", "center")
            .put("children", list(badge))

        val numberRow = node("row")
            .put("width", "fill")
            .put("gap", if (large) 10 else 8)
            .put("margin", edges(0, if (compactH) 4 else 8, 0, 2))
            .put("children", list(
                textNode(count.toString(), if (compactH) 46.0 else if (large) 74.0 else 60.0)
                    .put("fontWeight", "light")
                    .put("color", HONEY)
                    .put("alignY", "bottom"),
                textNode("款应用可更新", if (compactH) 16.0 else if (large) 22.0 else 18.0)
                    .put("fontWeight", "bold")
                    .put("color", PORCELAIN)
                    .put("alignY", "bottom")
                    .put("margin", edges(0, 0, 0, if (compactH) 8 else if (large) 13 else 10)),
            ))

        val subText = textNode(data.clean(desc).take(60), if (large) 15.0 else 12.5)
            .put("color", LINEN)
            .put("maxLines", 1)

        val divider = node("box")
            .put("width", "fill")
            .put("height", 1)
            .put("margin", edges(0, if (compactH) 8 else if (large) 16 else 12, 0, if (compactH) 8 else if (large) 16 else 12))
            .put("background", gradient(0, "#70FFD43B", "#14FFD43B"))

        val stripItems = JSONArray()
        val thumbW = if (compactH) 48 else if (large) 70 else 58
        val thumbH = if (compactH) 30 else if (large) 44 else 36
        data.updatable.take(3).forEach { app ->
            stripItems.put(
                imageNode(TileProvider.artUri(app.id).toString(), thumbW, thumbH)
                    .put("radius", if (large) 10 else 8)
                    .put("background", "#1C1814"),
            )
        }
        stripItems.put(node("box").put("weight", 1))
        stripItems.put(
            textNode("一键升级 →", if (large) 13.5 else 11.5)
                .put("fontWeight", "bold")
                .put("color", HONEY_SOFT)
                .put("background", "#2EFFD43B")
                .put("border", border(1.0, "#59FFD43B"))
                .put("radius", 14)
                .put("padding", if (large) edges(13, 6, 13, 6) else edges(10, 5, 10, 5))
                .put("alignY", "center"),
        )

        val bottomStrip = node("row")
            .put("width", "fill")
            .put("gap", if (large) 8 else 6)
            .put("alignY", "center")
            .put("children", stripItems)

        val content = node("column")
            .put("width", "fill")
            .put("height", "fill")
            .put("padding", if (large) edges(20, 18, 20, 18) else edges(16, 14, 16, 14))
            .put("children", list(
                headerRow,
                node("box").put("weight", 1),
                numberRow,
                subText,
                divider,
                bottomStrip,
            ))

        return actionable(
            node("box")
                .put("radius", if (large) 24 else 22)
                .put("background", gradient(315, "#80261C10", "#8015110D", "#800E0B09"))
                .put("border", border(1.0, "#52FFD43B"))
                .put("focus", focusSpec(scale = 1.03, ring = HONEY))
                .put("children", list(
                    imageNode(TileProvider.heroUpdatesUri(data.updatesKey).toString(), "fill", "fill")
                        .put("opacity", 0.80),
                    content,
                )),
            id = nodeId,
            label = "$count 款应用可更新",
            activity = data.activity,
            actionId = "installed",
        )
    }

    private fun buildTopicHero(data: Data, topic: Collection, itemId: String, large: Boolean, usedIds: MutableSet<String>): JSONObject {
        usedIds.add(itemId)
        val title = safeText(data.clean(topic.title), "精选专题", 40)
        val rawSub = data.clean(topic.subtitle)
        val subtitle = if (rawSub.isNotEmpty()) "${topic.apps.size} 款精选 · $rawSub" else "精选专题 · ${topic.apps.size} 款大屏应用"

        val badge = textNode("★ 精选专题", if (large) 13.0 else 11.5)
            .put("fontWeight", "bold")
            .put("color", HONEY_SOFT)
            .put("background", "#8016120E")
            .put("border", border(1.0, "#66FFD43B"))
            .put("radius", 14)
            .put("padding", if (large) edges(13, 5, 13, 5) else edges(10, 4, 10, 4))
            .put("margin", if (large) edges(18, 18, 18, 0) else edges(14, 14, 14, 0))
            .put("alignX", "start")
            .put("alignY", "top")

        val caption = node("column")
            .put("width", "fill")
            .put("alignY", "bottom")
            .put("padding", if (large) edges(20, 52, 20, 18) else edges(16, 42, 16, 14))
            .put("background", gradient(270, "#000C0A08", "#660C0A08", "#A60A0908"))
            .put("gap", if (large) 6 else 4)
            .put("children", list(
                textNode(title, if (large) 28.0 else 22.0)
                    .put("fontWeight", "bold")
                    .put("color", PORCELAIN)
                    .put("maxLines", 2)
                    .put("lineSpacing", 1.12),
                textNode(subtitle.take(80), if (large) 15.0 else 12.5)
                    .put("color", LINEN)
                    .put("maxLines", 1),
            ))

        return actionable(
            node("box")
                .put("radius", if (large) 24 else 22)
                .put("background", gradient(315, "#80221B14", "#80110E0B"))
                .put("border", border(1.0, "#38FFF2D6"))
                .put("focus", focusSpec(scale = 1.03, ring = HONEY))
                .put("children", list(
                    imageNode(TileProvider.heroTopicUri(topic.id).toString(), "fill", "fill")
                        .put("opacity", 0.80),
                    badge,
                    caption,
                )),
            id = itemId,
            label = "$title $subtitle",
            activity = data.activity,
            actionId = "topic:${topic.id}",
        )
    }

    private fun buildAppHero(data: Data, app: AppEntry, nodeId: String, large: Boolean, usedIds: MutableSet<String>): JSONObject {
        usedIds.add(nodeId)
        val title = safeText(data.clean(app.name), app.id, 40)
        val sub = data.clean(app.subtitle).ifEmpty { app.subCategoryLabel }

        val badge = textNode("★ 今日主推", if (large) 13.0 else 11.5)
            .put("fontWeight", "bold")
            .put("color", ESPRESSO)
            .put("shadow", false)
            .put("background", HONEY)
            .put("radius", 14)
            .put("padding", if (large) edges(13, 5, 13, 5) else edges(10, 4, 10, 4))
            .put("margin", if (large) edges(18, 18, 18, 0) else edges(14, 14, 14, 0))

        val caption = node("column")
            .put("width", "fill")
            .put("alignY", "bottom")
            .put("padding", if (large) edges(20, 52, 20, 18) else edges(16, 42, 16, 14))
            .put("background", gradient(270, "#000C0A08", "#660C0A08", "#A60A0908"))
            .put("gap", if (large) 6 else 4)
            .put("children", list(
                textNode(title, if (large) 28.0 else 22.0).put("fontWeight", "bold").put("color", PORCELAIN).put("maxLines", 2),
                textNode(sub.take(80), if (large) 15.0 else 12.5).put("color", LINEN).put("maxLines", 1),
            ))

        return actionable(
            node("box")
                .put("radius", if (large) 24 else 22)
                .put("background", gradient(315, "#80221B14", "#80110E0B"))
                .put("border", border(1.0, "#38FFF2D6"))
                .put("focus", focusSpec(scale = 1.03, ring = HONEY))
                .put("children", list(
                    imageNode(TileProvider.artUri(app.id).toString(), "fill", "fill")
                        .put("opacity", 0.80),
                    badge,
                    caption,
                )),
            id = nodeId,
            label = "$title $sub",
            activity = data.activity,
            actionId = "app:${app.id}",
        )
    }

    // ------------------------------------------------------------------ Column 2: Editorial Picks

    private fun buildEditorialPickCard(data: Data, app: AppEntry, nodeId: String, badgeText: String, indigoAccent: Boolean, large: Boolean): JSONObject {
        val title = safeText(data.clean(app.name), app.id, 40)
        val sub = data.clean(app.subtitle).ifEmpty { app.subCategoryLabel }

        val badge = textNode(badgeText, if (large) 12.5 else 10.5)
            .put("fontWeight", "medium")
            .put("color", if (indigoAccent) INDIGO_TEXT else "#F5FFF6DF")
            .put("background", if (indigoAccent) "#80161A33" else "#8014110D")
            .put("border", border(1.0, if (indigoAccent) "#59818CF8" else "#47FFD43B"))
            .put("radius", 12)
            .put("padding", if (large) edges(11, 4, 11, 4) else edges(8, 3, 8, 3))
            .put("margin", if (large) edges(14, 12, 14, 0) else edges(10, 10, 10, 0))

        val caption = node("column")
            .put("width", "fill")
            .put("alignY", "bottom")
            .put("padding", if (large) edges(16, 38, 16, 14) else edges(12, 30, 12, 10))
            .put("background", gradient(270, "#000A0908", "#660A0908", "#A60A0908"))
            .put("gap", if (large) 3 else 2)
            .put("children", list(
                textNode(title, if (large) 19.0 else 15.5).put("fontWeight", "bold").put("color", PORCELAIN),
                textNode(sub.take(60), if (large) 13.5 else 11.5).put("color", LINEN),
            ))

        return actionable(
            node("box")
                .put("width", "fill")
                .put("weight", 1)
                .put("radius", if (large) 20 else 18)
                .put("background", gradient(315, "#801E1813", "#80110E0B"))
                .put("border", border(1.0, "#2EFFF2D6"))
                .put("focus", focusSpec(scale = 1.04, ring = if (indigoAccent) INDIGO_RING else HONEY))
                .put("children", list(
                    imageNode(TileProvider.artUri(app.id).toString(), "fill", "fill")
                        .put("opacity", 0.80),
                    badge,
                    caption,
                )),
            id = nodeId,
            label = "$title $sub",
            activity = data.activity,
            actionId = "app:${app.id}",
        )
    }

    // ------------------------------------------------------------------ Column 3: Charts Vault & Quick Dock

    private fun buildChartRows(data: Data, large: Boolean, usedIds: MutableSet<String>): JSONArray {
        val rows = JSONArray()
        val rankColors = listOf(RANK_1, RANK_2, RANK_3)
        data.chartApps.take(3).forEachIndexed { idx, app ->
            val nodeId = normalizeId(app.id)
            if (!usedIds.add(nodeId)) return@forEachIndexed
            val title = safeText(data.clean(app.name), app.id, 40)
            val sub = if (data.hasStoreCharts) {
                val dl = data.stats[app.id]?.total ?: 0L
                if (dl > 0L) "↓ ${formatDownloads(dl)} · ${app.subCategoryLabel}" else "${app.subCategoryLabel} · 人气推荐"
            } else {
                val agoStr = data.ago(app.release.publishedAt, data.now)
                if (agoStr.isNotEmpty()) "★ ${data.stars(app.stars)} · $agoStr" else "★ ${data.stars(app.stars)} · ${app.subCategoryLabel}"
            }

            val rank = textNode("0${idx + 1}", if (large) 18.0 else 14.5)
                .put("width", if (large) 32 else 24)
                .put("fontWeight", "bold")
                .put("color", rankColors.getOrElse(idx) { SAND_MUTED })
                .put("textAlign", "center")
                .put("alignY", "center")

            val thumb = imageNode(
                TileProvider.artUri(app.id).toString(),
                if (large) 66 else 56,
                if (large) 41 else 35,
            )
                .put("radius", if (large) 10 else 8)
                .put("alignY", "center")
                .put("background", "#1C1814")

            val meta = node("column")
                .put("weight", 1)
                .put("alignY", "center")
                .put("gap", if (large) 3 else 2)
                .put("children", list(
                    textNode(title, if (large) 16.5 else 13.5).put("fontWeight", "medium").put("color", PORCELAIN),
                    textNode(sub.take(56), if (large) 13.0 else 11.0).put("color", LINEN),
                ))

            rows.put(
                actionable(
                    node("row")
                        .put("width", "fill")
                        .put("weight", 1)
                        .put("radius", if (large) 14 else 12)
                        .put("padding", if (large) edges(8, 0, 12, 0) else edges(6, 0, 8, 0))
                        .put("gap", if (large) 10 else 8)
                        .put("background", "#14FFF6E6")
                        .put("focus", focusSpec(
                            scale = 1.03,
                            ring = HONEY,
                            background = gradient(0, "#4DFFD43B", "#26F5A600"),
                        ))
                        .put("children", list(rank, thumb, meta)),
                    id = nodeId,
                    label = "${data.chartTitle} 第${idx + 1}名 $title $sub",
                    activity = data.activity,
                    actionId = "app:${app.id}",
                ),
            )
        }
        return rows
    }

    private fun buildChartsPanel(data: Data, rows: JSONArray, compact: Boolean, large: Boolean): JSONObject {
        val header = node("row")
            .put("width", "fill")
            .put("alignY", "center")
            .put("gap", if (large) 8 else 7)
            .put("margin", edges(4, 0, 4, if (compact) 4 else if (large) 8 else 6))
            .put("children", list(
                node("box")
                    .put("width", if (large) 4 else 3)
                    .put("height", if (large) 16 else 13)
                    .put("radius", 2)
                    .put("alignY", "center")
                    .put("background", HONEY),
                textNode(data.clean(data.chartTitle).take(24), if (large) 17.0 else 14.0)
                    .put("fontWeight", "bold")
                    .put("color", PORCELAIN)
                    .put("alignY", "center"),
                node("box").put("weight", 1),
                textNode("TOP 3", if (large) 12.5 else 10.5)
                    .put("fontWeight", "bold")
                    .put("letterSpacing", 0.14)
                    .put("color", HONEY_SOFT)
                    .put("alignY", "center"),
            ))

        val children = JSONArray().put(header)
        for (i in 0 until rows.length()) children.put(rows.getJSONObject(i))

        val padH = if (large) 14 else 10
        val padV = if (compact) 8 else if (large) 14 else 10
        return node("column")
            .put("width", "fill")
            .put("weight", 1)
            .put("radius", if (large) 22 else 20)
            .put("padding", edges(padH, padV, padH, padV))
            .put("gap", if (large) 8 else 6)
            .put("background", gradient(270, "#80191512", "#80100D0A"))
            .put("border", border(1.0, "#2EFFF2D6"))
            .put("children", children)
    }

    private fun buildQuickDock(data: Data, large: Boolean, usedIds: MutableSet<String>): JSONObject {
        val pills = JSONArray()
        val secondaryId = if (data.hasStoreCharts) "tab-github" else "tab-charts"
        val secondaryAction = if (data.hasStoreCharts) "tab:github" else "tab:charts"
        val secondaryTitle = if (data.hasStoreCharts) "★ 社区星选" else "热榜精选"
        val secondaryHint = if (data.hasStoreCharts && data.githubCount > 0) "${data.githubCount}款 →" else "全部 →"

        if (usedIds.add(secondaryId)) {
            pills.put(
                actionable(
                    node("row")
                        .put("weight", 1)
                        .put("height", "fill")
                        .put("radius", if (large) 16 else 14)
                        .put("padding", if (large) edges(16, 0, 14, 0) else edges(12, 0, 10, 0))
                        .put("alignY", "center")
                        .put("background", gradient(315, "#801C203D", "#80121429"))
                        .put("border", border(1.0, "#4D818CF8"))
                        .put("focus", focusSpec(
                            scale = 1.04,
                            ring = INDIGO_RING,
                            background = gradient(315, "#B82B3263", "#B81A1F42"),
                        ))
                        .put("children", list(
                            textNode(secondaryTitle, if (large) 15.5 else 13.0)
                                .put("fontWeight", "bold")
                                .put("color", INDIGO_TEXT)
                                .put("alignY", "center"),
                            node("box").put("weight", 1),
                            textNode(secondaryHint, if (large) 13.0 else 11.0)
                                .put("color", INDIGO_RING)
                                .put("alignY", "center"),
                        )),
                    id = secondaryId,
                    label = secondaryTitle,
                    activity = data.activity,
                    actionId = secondaryAction,
                ),
            )
        }

        if (usedIds.add("tab-search")) {
            pills.put(
                actionable(
                    node("row")
                        .put("weight", 1)
                        .put("height", "fill")
                        .put("radius", if (large) 16 else 14)
                        .put("padding", if (large) edges(16, 0, 14, 0) else edges(12, 0, 10, 0))
                        .put("alignY", "center")
                        .put("background", gradient(315, "#80241D14", "#8015110C"))
                        .put("border", border(1.0, "#42FFD43B"))
                        .put("focus", focusSpec(
                            scale = 1.04,
                            ring = HONEY,
                            background = gradient(315, "#B83D2F19", "#B8241B0E"),
                        ))
                        .put("children", list(
                            textNode("搜索应用", if (large) 15.5 else 13.0)
                                .put("fontWeight", "bold")
                                .put("color", PORCELAIN)
                                .put("alignY", "center"),
                            node("box").put("weight", 1),
                            textNode("速搜 →", if (large) 13.0 else 11.0)
                                .put("color", HONEY_SOFT)
                                .put("alignY", "center"),
                        )),
                    id = "tab-search",
                    label = "搜索应用",
                    activity = data.activity,
                    actionId = "tab:search",
                ),
            )
        }

        return node("row")
            .put("width", "fill")
            .put("height", if (large) 48 else 44)
            .put("gap", if (large) 12 else 10)
            .put("children", pills)
    }

    // ------------------------------------------------------------------ JSON Primitives

    private fun node(type: String): JSONObject = JSONObject().put("type", type)

    private fun textNode(text: String, sizeSp: Double): JSONObject =
        node("text").put("text", text).put("size", sizeSp)

    private fun imageNode(src: String, width: Any, height: Any): JSONObject =
        node("image").put("src", src).put("width", width).put("height", height).put("fit", "cover")

    private fun actionable(
        node: JSONObject,
        id: String,
        label: String,
        activity: String,
        actionId: String,
    ): JSONObject {
        val cleanLabel = label.filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }.trim()
        return node
            .put("id", id.take(40))
            .put("label", cleanLabel.ifEmpty { id }.take(120))
            .put("action", JSONObject().put("activity", activity).put("actionId", actionId.take(80)))
    }

    private fun focusSpec(scale: Double, ring: String, background: Any? = null): JSONObject =
        JSONObject()
            .put("scale", scale)
            .put("ring", ring)
            .apply { if (background != null) put("background", background) }

    private fun border(width: Double, color: String): JSONObject =
        JSONObject().put("width", width).put("color", color)

    private fun gradient(angle: Int, vararg colors: String): JSONObject =
        JSONObject().put("colors", JSONArray().apply { colors.forEach { put(it) } }).put("angle", angle)

    private fun edges(start: Int, top: Int, end: Int, bottom: Int): JSONArray =
        JSONArray().put(start).put(top).put(end).put(bottom)

    private fun list(vararg nodes: JSONObject): JSONArray =
        JSONArray().apply { nodes.forEach { put(it) } }

    private fun normalizeId(raw: String): String =
        raw.filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
            .trim()
            .ifEmpty { "item" }
            .take(40)

    private fun safeText(cleaned: String, fallback: String, maxLen: Int): String =
        cleaned.ifEmpty { fallback }.ifEmpty { "TVBee" }.take(maxLen)
}

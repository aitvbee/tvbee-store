package com.xingxuan.tv.ghcp

import android.net.Uri
import com.xingxuan.tv.BuildConfig
import com.xingxuan.tv.data.AppDownloadStats
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.data.Collection
import com.xingxuan.tv.data.formatDownloads
import com.xingxuan.tv.install.InstallState
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Where a card picked on the GenTV home leads inside TVBee市场. */
sealed interface HomeLink {
    data class App(val id: String) : HomeLink
    data class Topic(val id: String) : HomeLink
    data class TabDestination(val name: String) : HomeLink
    data object Installed : HomeLink
}

/**
 * What TVBee市场 shows on the GenTV home screen (GHCP 1) while its icon is focused in the first row.
 *
 * Hosts that advertise `mediaGrid` receive a four-column `media_grid` crafted in TVBee's dark-obsidian &
 * honey-glass gallery aesthetic:
 * - Column 1 (4:5 lead): updatable-apps spotlight when installed apps have updates, otherwise today's rotated topic.
 * - Column 2 (two 16:10 stacked cards with `showCaption = true`): two fresh editor's picks.
 * - Columns 3–4 (two 3-row lists with `imageAsBackground = true`):
 *     - With the full remote store catalog: "全站装机热榜" + "GitHub 星标榜".
 *     - With the bundled open-source catalog only: "GitHub 星标榜" + "本周黑马".
 *
 * Older hosts without `mediaGrid` receive a 6-card `media_row` (updates first, then daily picks).
 * No `background` is set: cards float cleanly above the user's own GenTV wallpaper per GHCP 1 defaults.
 */
object GenHomeContent {
    const val HOST_PACKAGE = "com.gentv.tv"
    const val ACTION_ID_EXTRA = "com.gentv.tv.home.ACTION_ID"
    private const val ROW_ITEMS = 6
    private const val ACTIVITY = "${BuildConfig.APPLICATION_ID}/com.xingxuan.tv.MainActivity"
    private val ALLOWED_TABS = setOf("home", "charts", "github", "video", "games", "tools", "family", "search")

    /** The deep link carried in [ACTION_ID_EXTRA]; null if unknown or malformed. */
    fun linkFromAction(actionId: String?): HomeLink? {
        if (actionId.isNullOrBlank()) return null
        if (actionId == "installed") return HomeLink.Installed
        val (kind, id) = actionId.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
        return when (kind) {
            "app" -> id.takeIf { TileProvider.ID.matches(it) }?.let { HomeLink.App(it) }
            "topic" -> id.takeIf { TileProvider.ID.matches(it) }?.let { HomeLink.Topic(it) }
            "tab" -> id.takeIf { it in ALLOWED_TABS }?.let { HomeLink.TabDestination(it) }
            else -> null
        }
    }

    private const val MAX_SNAPSHOT_BYTES = 65_536

    /**
     * Picks the richest template the host advertises (strict GHCP 1 version adaptation):
     * 1. `layout >= 1` -> custom Obsidian & Honey Bento (`template = "layout"`, `level = 1`)
     * 2. `mediaGrid == true` -> 4-column `media_grid`
     * 3. otherwise -> base `media_row`
     * Any build error, tiny canvas, or 64 KiB overflow falls back gracefully to the next tier.
     */
    fun snapshot(
        catalog: Catalog,
        states: Map<String, InstallState>,
        grid: Boolean,
        layoutLevel: Int = 0,
        layoutWidthDp: Int = 0,
        layoutHeightDp: Int = 0,
        stats: Map<String, AppDownloadStats> = emptyMap(),
        today: LocalDate = LocalDate.now(),
        now: Instant = Instant.now(),
    ): JSONObject {
        if (layoutLevel >= GenHomeLayout.LEVEL) {
            val custom = runCatching {
                layoutSnapshot(catalog, states, stats, layoutWidthDp, layoutHeightDp, today, now)
            }.getOrNull()
            if (custom != null && custom.toString().toByteArray(StandardCharsets.UTF_8).size <= MAX_SNAPSHOT_BYTES) {
                return custom
            }
        }
        return if (grid) grid(catalog, states, stats, today, now) else row(catalog, states, today)
    }

    private fun layoutSnapshot(
        catalog: Catalog,
        states: Map<String, InstallState>,
        stats: Map<String, AppDownloadStats>,
        widthDp: Int,
        heightDp: Int,
        today: LocalDate,
        now: Instant,
    ): JSONObject? {
        val updatable = updates(catalog, states)
        val ghApps = catalog.apps.filter { it.isGitHub }
        val storeApps = catalog.apps.filter { !it.isGitHub && it.tier < 2 }
        val rankScore: (AppEntry) -> Long = { it.popularity.toLong() + (stats[it.id]?.recent7d ?: 0L) * 35L }

        val hasStoreCharts = storeApps.size >= 3
        val chartTitle = if (hasStoreCharts) HOT_BOARD else STAR_BOARD
        val chartApps = if (hasStoreCharts) {
            storeApps.sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore)).take(3)
        } else {
            ghApps.sortedByDescending { it.stars }.take(3)
        }
        val reservedForCharts = chartApps.map { it.id }.toSet()

        val pickPool = (catalog.picks + catalog.featured.map { it.app })
            .distinct()
            .mapNotNull { catalog.app(it) }
            .filter { it.id !in reservedForCharts }
        val picks = rotate(fresh(pickPool, states), today, keepLead = false).take(2)
        val topic = if (updatable.isEmpty()) rotate(catalog.collections, today, keepLead = false).firstOrNull() else null
        val updatesKey = if (updatable.isNotEmpty()) {
            updatable.take(3).joinToString(",") { "${it.id}@${it.release.tag}" }.hashCode().toUInt().toString(16)
        } else ""

        val layoutObj = GenHomeLayout.build(
            GenHomeLayout.Data(
                activity = ACTIVITY,
                updatable = updatable,
                updatesKey = updatesKey,
                topic = topic,
                picks = picks,
                chartTitle = chartTitle,
                chartApps = chartApps,
                hasStoreCharts = hasStoreCharts,
                stats = stats,
                githubCount = ghApps.size,
                now = now,
                clean = ::clean,
                stars = ::stars,
                ago = ::ago,
            ),
            widthDp = widthDp,
            heightDp = heightDp,
        ) ?: return null

        val keyParts = buildList {
            if (updatable.isNotEmpty()) add("upd:$updatesKey") else topic?.let { add("topic-${it.id}") }
            picks.forEach { add("${it.id}@${it.release.tag}") }
            chartApps.forEach { add("${it.id}@${it.release.tag}") }
            add("${widthDp}x${heightDp}")
        }
        val key = keyParts.joinToString(",").hashCode().toUInt().toString(16)
        return base(
            id = "layout-${today.toEpochDay()}-$key",
            template = "layout",
            title = if (updatable.isNotEmpty()) "TVBee市场 · ${updatable.size} 款应用可更新" else "TVBee市场 · 今日精选",
            subtitle = null,
            ttl = if (updatable.isNotEmpty()) 120 else 300,
            items = JSONArray(),
        ).put("layout", layoutObj)
    }

    private fun updates(catalog: Catalog, states: Map<String, InstallState>): List<AppEntry> =
        catalog.apps.filter { (states[it.id] as? InstallState.Installed)?.update == true }

    private fun grid(
        catalog: Catalog,
        states: Map<String, InstallState>,
        stats: Map<String, AppDownloadStats>,
        today: LocalDate,
        now: Instant,
    ): JSONObject {
        val updatable = updates(catalog, states)
        val ghApps = catalog.apps.filter { it.isGitHub }
        val storeApps = catalog.apps.filter { !it.isGitHub && it.tier < 2 }
        val rankScore: (AppEntry) -> Long = { it.popularity.toLong() + (stats[it.id]?.recent7d ?: 0L) * 35L }

        val usedIds = HashSet<String>(12)
        val items = JSONArray()
        val keyParts = ArrayList<String>(12)

        // Column 1: Lead card (4:5) — actionable updates beacon when available, else daily curated topic
        if (updatable.isNotEmpty()) {
            val uKey = updatable.take(3).joinToString(",") { "${it.id}@${it.release.tag}" }
                .hashCode().toUInt().toString(16)
            val names = updatable.take(2).joinToString(" · ") { clean(it.name) }
            val sub = if (names.isNotEmpty() && names.length <= 24) "$names 等待升级" else "一键升级 · 保持大屏最新"
            items.put(
                JSONObject()
                    .put("id", "route-installed")
                    .put("title", "${updatable.size} 款应用可更新")
                    .put("subtitle", clean(sub).take(160))
                    .put("image", TileProvider.updatesUri(uKey).toString())
                    .put("activity", ACTIVITY)
                    .put("actionId", "installed"),
            )
            usedIds.add("route-installed")
            keyParts.add("upd:$uKey")
        } else {
            val topic = rotate(catalog.collections, today, keepLead = false).firstOrNull()
            if (topic != null) {
                val itemId = "topic-${topic.id}"
                items.put(topicItem(topic))
                usedIds.add(itemId)
                keyParts.add(itemId)
            }
        }

        // Columns 3 & 4 rankings computed first so Column 2 editor's picks never duplicate ranked apps
        val hasStoreCharts = storeApps.size >= 3
        val list1Group: String
        val list1Apps: List<AppEntry>
        val list2Group: String
        val list2Apps: List<AppEntry>

        if (hasStoreCharts) {
            list1Group = HOT_BOARD
            list1Apps = storeApps
                .sortedWith(compareBy<AppEntry> { it.tier }.thenByDescending(rankScore))
                .take(3)
            val list1Ids = list1Apps.map { it.id }.toSet()
            list2Group = STAR_BOARD
            list2Apps = ghApps
                .filter { it.id !in list1Ids }
                .sortedByDescending { it.stars }
                .take(3)
        } else {
            list1Group = STAR_BOARD
            list1Apps = ghApps.sortedByDescending { it.stars }.take(3)
            val list1Ids = list1Apps.map { it.id }.toSet()
            list2Group = DARK_HORSES
            val restGh = ghApps.filter { it.id !in list1Ids }
            fun within(days: Long) = restGh.filter { a ->
                runCatching { Instant.parse(a.release.publishedAt) }.getOrNull()
                    ?.let { Duration.between(it, now).toDays() < days } == true
            }
            list2Apps = (listOf(within(7), within(30)).firstOrNull { it.size >= 3 } ?: restGh)
                .sortedByDescending { it.stars }
                .take(3)
        }

        val reservedForLists = (list1Apps + list2Apps).map { it.id }.toSet()

        // Column 2: Two 16:10 stacked editorial spotlight cards with showCaption = true
        val pickPool = (catalog.picks + catalog.featured.map { it.app })
            .distinct()
            .mapNotNull { catalog.app(it) }
            .filter { it.id !in reservedForLists }
        val picks = rotate(fresh(pickPool, states), today, keepLead = false).take(2)
        for (a in picks) {
            if (!usedIds.add(a.id)) continue
            val sub = clean(a.subtitle).ifEmpty { a.subCategoryLabel }
            items.put(spotlightItem(a, sub))
            keyParts.add("${a.id}@${a.release.tag}")
        }

        // Column 3: First 3-row card list (imageAsBackground = true)
        for (a in list1Apps) {
            if (!usedIds.add(a.id)) continue
            val sub = if (hasStoreCharts) {
                val dl = stats[a.id]?.total ?: 0L
                if (dl > 0L) "↓ ${formatDownloads(dl)} · ${a.subCategoryLabel}" else "${a.subCategoryLabel} · 人气推荐"
            } else {
                "★ ${stars(a.stars)} · ${a.subCategoryLabel}"
            }
            items.put(rowItem(a, sub, list1Group))
            keyParts.add("${a.id}@${a.release.tag}")
        }

        // Column 4: Second 3-row card list (imageAsBackground = true)
        for (a in list2Apps) {
            if (!usedIds.add(a.id)) continue
            val sub = if (hasStoreCharts) {
                "★ ${stars(a.stars)} · ${a.subCategoryLabel}"
            } else {
                listOf("★ ${stars(a.stars)}", ago(a.release.publishedAt, now))
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
            }
            items.put(rowItem(a, sub, list2Group))
            keyParts.add("${a.id}@${a.release.tag}")
        }

        val key = keyParts.joinToString(",").hashCode().toUInt().toString(16)
        return base(
            id = "grid-${today.toEpochDay()}-$key",
            template = "media_grid",
            title = if (updatable.isNotEmpty()) "发现新版本" else "今日精选",
            subtitle = null,
            ttl = if (updatable.isNotEmpty()) 120 else 300,
            items = items,
        )
    }

    private const val HOT_BOARD = "全站装机热榜"
    private const val STAR_BOARD = "GitHub 星标榜"
    private const val DARK_HORSES = "本周黑马"

    /** 7642 → "7.6k", 512 → "512". */
    private fun stars(n: Int): String = if (n >= 1000) "%.1fk".format(n / 1000.0).replace(".0k", "k") else n.toString()

    /** `media_row` for older hosts: six app cards, updates first, then editorial order rotated daily. */
    private fun row(catalog: Catalog, states: Map<String, InstallState>, today: LocalDate): JSONObject {
        val updates = updates(catalog, states)
        val shown = updates.take(ROW_ITEMS)
        val picks = rotate(fresh(editorialOrder(catalog), states), today, keepLead = true)
            .filter { p -> shown.none { it.id == p.id } }
            .take(ROW_ITEMS - shown.size)
        val usedIds = HashSet<String>(ROW_ITEMS)
        val items = JSONArray()
        for (a in shown) {
            if (usedIds.add(a.id)) {
                items.put(legacyRowItem(a, updateLine(a, states[a.id] as InstallState.Installed)))
            }
        }
        for (a in picks) {
            if (usedIds.add(a.id)) {
                items.put(legacyRowItem(a, a.subtitle))
            }
        }
        val key = (shown + picks).joinToString(",") { it.id + "@" + it.release.tag }.hashCode().toUInt().toString(16)
        return if (updates.isNotEmpty()) base(
            id = "updates-${today.toEpochDay()}-$key",
            template = "media_row",
            title = "${updates.size} 款应用可以更新",
            subtitle = if (picks.isEmpty()) "新版本已同步至 TVBee 市场" else "新版本已同步 · 后面是今日精选",
            ttl = 120,
            items = items,
        ) else base(
            id = "picks-${today.toEpochDay()}-$key",
            template = "media_row",
            title = "TVBee 市场精选",
            subtitle = "大屏电视应用精选 · 一键安装",
            ttl = 300,
            items = items,
        )
    }

    private fun ago(iso: String, now: Instant): String {
        val t = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
        val days = Duration.between(t, now).toDays()
        return when {
            days <= 0 -> "今天"
            days == 1L -> "昨天"
            days < 30 -> "$days 天前"
            days < 365 -> "${days / 30} 个月前"
            else -> "${days / 365} 年前"
        }
    }

    private fun updateLine(a: AppEntry, installed: InstallState.Installed): String {
        val from = version(installed.versionName)
        val to = version(a.release.tag)
        return if (from.isNotEmpty() && to.isNotEmpty() && from != to) "可更新 · $from → $to" else "有新版本 ${clean(a.release.tag)}"
    }

    private fun version(s: String): String = VERSION.find(s)?.value.orEmpty()
    private val VERSION = Regex("\\d+(?:\\.\\d+)+")

    private fun editorialOrder(catalog: Catalog): List<AppEntry> =
        (catalog.featured.map { it.app } + catalog.picks + catalog.collections.flatMap { it.apps })
            .distinct()
            .mapNotNull { catalog.app(it) }

    private fun fresh(pool: List<AppEntry>, states: Map<String, InstallState>): List<AppEntry> {
        val notInstalled = pool.filter { states[it.id] is InstallState.NotInstalled || states[it.id] == null }
        return if (notInstalled.size >= 3) notInstalled else pool
    }

    private fun <T> rotate(list: List<T>, today: LocalDate, keepLead: Boolean): List<T> {
        if (list.isEmpty()) return list
        val fixed = if (keepLead) list.take(1) else emptyList()
        val rest = list.drop(fixed.size)
        if (rest.isEmpty()) return fixed
        val shift = Math.floorMod(today.toEpochDay(), rest.size.toLong()).toInt()
        return fixed + rest.drop(shift) + rest.take(shift)
    }

    private fun topicItem(c: Collection) = JSONObject()
        .put("id", "topic-${c.id}")
        .put("title", nonEmptyTitle(c.title, "精选专题"))
        .put("subtitle", "精选专题 · ${c.apps.size} 款应用")
        .put("image", TileProvider.topicUri(c.id).toString())
        .put("activity", ACTIVITY)
        .put("actionId", "topic:${c.id}")

    private fun spotlightItem(a: AppEntry, subtitle: String) = JSONObject()
        .put("id", a.id)
        .put("title", nonEmptyTitle(a.name, a.id))
        .put("subtitle", clean(subtitle).take(160))
        .put("image", TileProvider.spotlightUri(a.id).toString())
        .put("showCaption", true)
        .put("activity", ACTIVITY)
        .put("actionId", "app:${a.id}")

    private fun rowItem(a: AppEntry, subtitle: String, group: String) = JSONObject()
        .put("id", a.id)
        .put("title", nonEmptyTitle(a.name, a.id))
        .put("subtitle", clean(subtitle).take(160))
        .put("group", clean(group).take(24))
        .put("image", TileProvider.rowUri(a.id).toString())
        .put("imageAsBackground", true)
        .put("activity", ACTIVITY)
        .put("actionId", "app:${a.id}")

    private fun legacyRowItem(a: AppEntry, subtitle: String) = JSONObject()
        .put("id", a.id)
        .put("title", nonEmptyTitle(a.name, a.id))
        .put("subtitle", clean(subtitle).take(160))
        .put("image", TileProvider.uri(a.id).toString())
        .put("activity", ACTIVITY)
        .put("actionId", "app:${a.id}")

    private fun base(id: String, template: String, title: String, subtitle: String?, ttl: Int, items: JSONArray) = JSONObject()
        .put("protocolMajor", 1)
        .put("snapshotId", clean(id).ifEmpty { "tvbee-snapshot" }.take(80))
        .put("template", template)
        .put("title", nonEmptyTitle(title, "TVBee市场"))
        .apply { if (!subtitle.isNullOrBlank()) put("subtitle", clean(subtitle).take(160)) }
        .put("privacy", "public")
        .put("ttlSeconds", ttl.coerceIn(1, 300))
        .put("items", items)

    private fun nonEmptyTitle(raw: String, fallback: String): String =
        clean(raw).ifEmpty { clean(fallback) }.ifEmpty { "TVBee" }.take(80)

    /** GHCP rejects ISO control characters and Unicode bidi override/isolate controls in any string. */
    private fun clean(s: String): String =
        s.filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }.trim()

    /** Every cover directory, granted read-only to the UID-verified GenTV host as a prefix. */
    val coverPrefixes: List<Uri> get() = TileProvider.prefixes
}

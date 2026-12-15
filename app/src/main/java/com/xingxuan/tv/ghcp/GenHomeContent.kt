package com.xingxuan.tv.ghcp

import android.net.Uri
import com.xingxuan.tv.BuildConfig
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.Catalog
import com.xingxuan.tv.data.Collection
import com.xingxuan.tv.install.InstallState
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Where a card picked on the GenTV home leads inside 星选 TV. */
sealed interface HomeLink {
    data class App(val id: String) : HomeLink
    data class Topic(val id: String) : HomeLink
}

/**
 * What 星选 TV shows on the GenTV home screen (GHCP 1) while its icon is focused in the first row.
 *
 * Hosts that advertise `mediaGrid` get a `media_grid` in four columns: one topic (专题合集, rotated daily), two editor's
 * picks not installed yet, and two short lists, GitHub 星标榜 and 本周黑马. Older hosts get a `media_row` of six app
 * cards: installed apps with an update first ("可更新 · a → b"), then the day's picks.
 *
 * Every card opens 星选 TV: an app card its detail page (actionId `app:<id>`), a topic card its list (`topic:<id>`).
 * No background: the cards float on the user's own wallpaper, the protocol's default.
 */
object GenHomeContent {
    const val HOST_PACKAGE = "com.gentv.tv"
    const val ACTION_ID_EXTRA = "com.gentv.tv.home.ACTION_ID"
    private const val ROW_ITEMS = 6
    private const val ACTIVITY = "${BuildConfig.APPLICATION_ID}/com.xingxuan.tv.MainActivity"

    /** The deep link carried in [ACTION_ID_EXTRA]; null if it isn't one of ours. Root drops ids it doesn't know. */
    fun linkFromAction(actionId: String?): HomeLink? {
        val (kind, id) = actionId?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return null
        if (!TileProvider.ID.matches(id)) return null
        return when (kind) {
            "app" -> HomeLink.App(id)
            "topic" -> HomeLink.Topic(id)
            else -> null
        }
    }

    fun snapshot(
        catalog: Catalog, states: Map<String, InstallState>, grid: Boolean, today: LocalDate = LocalDate.now(),
    ): JSONObject = if (grid) grid(catalog, states, today) else row(catalog, states, today)

    private fun updates(catalog: Catalog, states: Map<String, InstallState>) =
        catalog.apps.filter { (states[it.id] as? InstallState.Installed)?.update == true }

    /**
     * `media_grid`, four columns: one topic (tall lead card), two editor's picks not installed yet, and two lists of
     * three — "GitHub 星标榜" (most stars in the catalog) and "本周黑马".
     *
     * The catalog has no star history, so 本周黑马 is the best-starred apps outside the star board that shipped a
     * release in the last 7 days (30 if that leaves fewer than three, then any): popular, and moving right now.
     */
    private fun grid(catalog: Catalog, states: Map<String, InstallState>, today: LocalDate): JSONObject {
        val topic = rotate(catalog.collections, today, keepLead = false).firstOrNull()
        // GenTV drops the whole snapshot when two items share an id, so no app may appear twice. The star board is
        // a ranking and stays exact; the picks come from the editor's list without the board's apps.
        val ghApps = catalog.apps.filter { it.isGitHub }
        val board = ghApps.sortedByDescending { it.stars }.take(3)
        val picks = rotate(fresh(catalog.picks.mapNotNull { catalog.app(it) }.filter { it !in board }, states),
            today, keepLead = false).take(2)
        val rest = ghApps.filter { it !in board && it !in picks }
        val now = java.time.Instant.now()
        fun within(days: Long) = rest.filter { a ->
            runCatching { java.time.Instant.parse(a.release.publishedAt) }.getOrNull()
                ?.let { java.time.Duration.between(it, now).toDays() < days } == true
        }
        val darkHorses = (listOf(within(7), within(30)).firstOrNull { it.size >= 3 } ?: rest)
            .sortedByDescending { it.stars }.take(3)

        val items = JSONArray()
        topic?.let { items.put(topicItem(it)) }
        for (a in picks) items.put(appItem(a, a.subtitle, icon = true))
        for (a in board) items.put(appItem(a, "★ ${stars(a.stars)}", icon = true).put("group", BOARD))
        // "★ 13.7k · 昨天": the list is narrow, and under 本周黑马 the date reads as the latest release.
        for (a in darkHorses) items.put(appItem(a, listOf("★ ${stars(a.stars)}", ago(a.release.publishedAt))
            .filter { it.isNotEmpty() }.joinToString(" · "), icon = true).put("group", DARK_HORSES))
        val key = (listOfNotNull(topic?.id) + (picks + board + darkHorses).map { it.id + "@" + it.release.tag })
            .joinToString(",").hashCode().toUInt().toString(16)
        return base(
            id = "grid-${today.toEpochDay()}-$key",
            template = "media_grid",
            title = "今日推荐",
            subtitle = null,
            ttl = 300,
            items = items,
        )
    }

    private const val BOARD = "GitHub 星标榜"
    private const val DARK_HORSES = "本周黑马"

    /** 7642 → "7.6k", 512 → "512". */
    private fun stars(n: Int): String = if (n >= 1000) "%.1fk".format(n / 1000.0).replace(".0k", "k") else n.toString()

    /** `media_row` for older hosts: six app cards, updates first, then the editorial order rotated daily. */
    private fun row(catalog: Catalog, states: Map<String, InstallState>, today: LocalDate): JSONObject {
        val updates = updates(catalog, states)
        val shown = updates.take(ROW_ITEMS)
        // A media row sizes its cards by how many there are (up to three across): one or two would be stretched wide
        // and their tiles blown up, so the row is always topped up with the day's picks.
        val picks = rotate(fresh(editorialOrder(catalog), states), today, keepLead = true)
            .filter { p -> shown.none { it.id == p.id } }.take(ROW_ITEMS - shown.size)
        val items = JSONArray()
        for (a in shown) items.put(appItem(a, updateLine(a, states[a.id] as InstallState.Installed), icon = false))
        for (a in picks) items.put(appItem(a, a.subtitle, icon = false))
        val key = (shown + picks).joinToString(",") { it.id + "@" + it.release.tag }.hashCode().toUInt().toString(16)
        return if (updates.isNotEmpty()) base(
            id = "updates-${today.toEpochDay()}-$key",
            template = "media_row",
            title = "${updates.size} 款应用可以更新",
            subtitle = if (picks.isEmpty()) "新版本来自 TVBee 市场同步" else "新版本来自 TVBee 市场同步 · 后面是今日推荐",
            ttl = 120,
            items = items,
        ) else base(
            id = "picks-${today.toEpochDay()}-$key",
            template = "media_row",
            title = "TVBee 精选",
            subtitle = "精选开源电视应用，一键安装 · 共 ${catalog.apps.size} 款",
            ttl = 300,
            items = items,
        )
    }

    private fun ago(iso: String): String {
        val t = runCatching { java.time.Instant.parse(iso) }.getOrNull() ?: return ""
        val days = java.time.Duration.between(t, java.time.Instant.now()).toDays()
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

    /** "kotlin-v0.16.25" / "v1.2.0" / "1.2.0-beta" → the dotted number; empty if there isn't one. */
    private fun version(s: String): String = VERSION.find(s)?.value.orEmpty()
    private val VERSION = Regex("\\d+(?:\\.\\d+)+")

    /** The featured apps, then the shelf picks, then every collection in turn. */
    private fun editorialOrder(catalog: Catalog): List<AppEntry> =
        (catalog.featured.map { it.app } + catalog.picks + catalog.collections.flatMap { it.apps })
            .distinct().mapNotNull { catalog.app(it) }

    /** Apps not installed yet, unless that leaves too few to fill a row. */
    private fun fresh(pool: List<AppEntry>, states: Map<String, InstallState>): List<AppEntry> {
        val notInstalled = pool.filter { states[it.id] is InstallState.NotInstalled || states[it.id] == null }
        return if (notInstalled.size >= 3) notInstalled else pool
    }

    /** A different start each day; the first entry (the week's lead) can stay put. */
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
        .put("title", clean(c.title).take(80))
        .put("subtitle", "专题 · ${c.apps.size} 款应用")
        .put("image", TileProvider.topicUri(c.id).toString())
        .put("activity", ACTIVITY)
        .put("actionId", "topic:${c.id}")

    private fun appItem(a: AppEntry, subtitle: String, icon: Boolean) = JSONObject()
        .put("id", a.id)
        .put("title", clean(a.name).take(80))
        .put("subtitle", clean(subtitle).take(160))
        .put("image", (if (icon) TileProvider.iconUri(a.id) else TileProvider.uri(a.id)).toString())
        .put("activity", ACTIVITY)
        .put("actionId", "app:${a.id}")

    private fun base(id: String, template: String, title: String, subtitle: String?, ttl: Int, items: JSONArray) = JSONObject()
        .put("protocolMajor", 1)
        .put("snapshotId", id.take(80))
        .put("template", template)
        .put("title", title)
        .apply { if (subtitle != null) put("subtitle", subtitle) }
        .put("privacy", "public")
        .put("ttlSeconds", ttl)
        .put("items", items)

    /** GHCP rejects control characters and bidi overrides/isolates in any string. */
    private fun clean(s: String): String =
        s.filterNot { it.isISOControl() || it in '‪'..'‮' || it in '⁦'..'⁩' }.trim()

    /** Every cover directory, each granted to the host as one prefix: all of it is public catalog artwork. */
    val coverPrefixes: List<Uri> get() = TileProvider.prefixes
}

package com.xingxuan.tv.data

import kotlinx.serialization.Serializable

@Serializable
data class Catalog(
    /** Format of this file; a remote catalog newer than [CatalogRepository.SCHEMA] is ignored. */
    val schemaVersion: Int = 1,
    /** Lowest versionCode of 星选 TV that can show this catalog (set by tools/publish_catalog.sh). */
    val minAppVersion: Int = 0,
    val generatedAt: String = "",
    val apps: List<AppEntry> = emptyList(),
    val featured: List<Featured> = emptyList(),
    val picks: List<String> = emptyList(),
    val collections: List<Collection> = emptyList(),
) {
    private val byId: Map<String, AppEntry> by lazy { apps.associateBy { it.id } }
    fun app(id: String): AppEntry? = byId[id]
    fun apps(ids: List<String>): List<AppEntry> = ids.mapNotNull { byId[it] }
}

@Serializable
data class AppEntry(
    val id: String,
    /** "github" (curated open-source) or external remote catalog source. */
    val source: String = "github",
    val repo: String = "",
    val zndsUrl: String? = null,
    val name: String,
    val category: String,
    /** Fine-grained scenario bucket inside a top-level tab (e.g. "vod_main", "cloud_nas", "commercial"). */
    val subCategory: String = "",
    val tags: List<String> = emptyList(),
    /** Pre-computed full pinyin + initials (e.g. "yinheqiyiguo yhqyg") for TV English keyboard search. */
    val pinyin: String = "",
    /** Recommendation weight tier: 0 = S-tier featured, 1 = A-tier regular, 2 = B-tier folded (commercial/reskinned). */
    val tier: Int = 1,
    /** Unified popularity score (0..10000) for cross-source charts and default ordering. */
    val popularity: Int = 0,
    val subtitle: String,
    val description: String,
    val supports: List<String> = emptyList(),
    val owner: String = "",
    val stars: Int = 0,
    val forks: Int = 0,
    val openIssues: Int = 0,
    val license: String = "",
    val language: String = "",
    val pushedAt: String = "",
    val repoDescription: String = "",
    val homepage: String = "",
    val defaultBranch: String = "main",
    val releaseCount: Int = 0,
    val prerelease: Boolean = false,
    val include: String = "\\.apk$",
    val packageName: String? = null,
    val versionCode: Long? = null,
    /** The release tag [versionCode] was read from (the bundled release). */
    val codeTag: String? = null,
    val versionName: String? = null,
    val minSdk: Int? = null,
    val tvReady: Boolean? = null,
    val release: Release,
    val tile: String,
    val tileSource: String = "",
    val color: String = "#5A6478",
    val colorDark: String = "#2A2F38",
    val screenshots: List<String> = emptyList(),
    /** Detail-page artwork chosen by the build script: a URL, or a path inside the bundled assets. */
    val hero: String? = null,
    /** Blurred colour field made from the tile; bundled for GitHub apps, drawn under [hero]. */
    val ambient: String? = null,
) {
    val isGitHub: Boolean get() = source == "github" && repo.isNotBlank()

    /** Square icon URL rendered onto a native 16:10 colour gradient card in Compose (zero APK image bloat). */
    val isRemoteIconTile: Boolean get() = tileSource == "remote_icon"

    val categoryLabel: String
        get() = if (AppLocale.isEnglish) {
            when (category) {
                "video" -> "Video"
                "game" -> "Games"
                "tool" -> "Tools"
                "launcher" -> "Launcher"
                "screensaver" -> "Screensaver"
                "family" -> "Family"
                else -> "Apps"
            }
        } else {
            when (category) {
                "video" -> "影音"
                "game" -> "游戏"
                "tool" -> "工具"
                "launcher" -> "桌面"
                "screensaver" -> "屏保"
                "family" -> "家庭"
                else -> "应用"
            }
        }

    val subCategoryLabel: String
        get() = (if (AppLocale.isEnglish) SUB_CATEGORY_LABELS_EN[subCategory] else SUB_CATEGORY_LABELS[subCategory]) ?: categoryLabel

    /** Primary micro-badge shown on tiles and detail pages to highlight differentiation. */
    val primaryBadge: String?
        get() = if (AppLocale.isEnglish) {
            when {
                isGitHub && "noads" in tags -> "Ad-Free"
                isGitHub -> "Open Source"
                "nas" in tags -> "NAS Pick"
                "official" in tags -> "Official"
                "commercial" in tags -> "Pro"
                else -> null
            }
        } else {
            when {
                isGitHub && "noads" in tags -> "开源无广"
                isGitHub -> "GitHub 开源"
                "nas" in tags -> "NAS 必备"
                "official" in tags -> "官方"
                "commercial" in tags -> "商用"
                else -> null
            }
        }

    /** Bundled tiles are asset paths; tiles of remote catalog apps are URLs. */
    val tileUri: String get() = if ("://" in tile || tile.isEmpty()) tile else "file:///android_asset/$tile"
    val repoUrl: String get() = if (repo.isNotBlank()) "https://github.com/$repo" else (zndsUrl ?: homepage)
}

val SUB_CATEGORY_LABELS: Map<String, String> = mapOf(
    "vod_main" to "主流影视",
    "theater_player" to "影院播放器",
    "music_ktv" to "音乐与 K 歌",
    "clean_client" to "清爽与聚合",
    "opera_sports" to "戏曲体育",
    "cloud_stream" to "云游戏串流",
    "emulator" to "复古模拟器",
    "casual_board" to "休闲棋牌",
    "action_rpg" to "动作网游",
    "cast_transfer" to "投屏与快传",
    "cloud_nas" to "网盘私有云",
    "launcher_screen" to "桌面与屏保",
    "system_net" to "系统与网络",
    "input_office" to "浏览与办公",
    "commercial" to "商用大屏",
    "kids_early" to "幼儿启蒙",
    "k12_study" to "同步课堂",
    "fitness_dance" to "健身广场舞",
    "smart_home" to "安防居家",
    "news_finance" to "新闻财经",
)

val SUB_CATEGORY_LABELS_EN: Map<String, String> = mapOf(
    "vod_main" to "Streaming VOD",
    "theater_player" to "Media Player",
    "music_ktv" to "Music & KTV",
    "clean_client" to "Clean Client",
    "opera_sports" to "Sports & Kids",
    "cloud_stream" to "Cloud Gaming",
    "emulator" to "Retro Emulator",
    "casual_board" to "Casual & Board",
    "action_rpg" to "Action & RPG",
    "cast_transfer" to "Cast & Share",
    "cloud_nas" to "Cloud & NAS",
    "launcher_screen" to "Launcher",
    "system_net" to "System & Net",
    "input_office" to "Browser & IME",
    "commercial" to "Commercial",
    "kids_early" to "Kids Learning",
    "k12_study" to "Education",
    "fitness_dance" to "Fitness",
    "smart_home" to "Smart Home",
    "news_finance" to "News & Finance",
)

@Serializable
data class Release(
    val tag: String,
    val name: String = "",
    val publishedAt: String = "",
    val prerelease: Boolean = false,
    val url: String = "",
    val notes: List<String> = emptyList(),
    val assets: List<ApkAsset> = emptyList(),
)

@Serializable
data class ApkAsset(
    val name: String,
    val size: Long,
    val url: String,
    val sha256: String = "",
    val abis: List<String> = emptyList(),
)

@Serializable
data class Featured(
    val app: String,
    val eyebrow: String,
    val headline: String,
    val hero: String? = null,
)

@Serializable
data class Collection(
    val id: String,
    val title: String,
    val subtitle: String,
    val colors: List<String>,
    val apps: List<String>,
)

fun formatStars(n: Int): String = when {
    n >= 1000 -> {
        val k = n / 100 / 10.0
        if (k >= 100) "${k.toInt()}k" else "${"%.1f".format(k)}k"
    }
    else -> n.toString()
}

fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return if (AppLocale.isEnglish) "Unknown" else "未知"
    val mb = bytes / 1048576.0
    return if (mb >= 100) "${mb.toInt()} MB" else "${"%.1f".format(mb)} MB"
}

fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return ""
    val kb = bytesPerSec / 1024.0
    return when {
        kb >= 1024.0 -> "${"%.1f".format(kb / 1024.0)} MB/s"
        kb >= 100.0 -> "${kb.toInt()} KB/s"
        else -> "${kb.coerceAtLeast(1.0).toInt()} KB/s"
    }
}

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
        get() = when (AppLocale.activeLang) {
            AppLang.EN -> when (category) {
                "video" -> "Video"
                "game" -> "Games"
                "tool" -> "Tools"
                "launcher" -> "Launcher"
                "screensaver" -> "Screensaver"
                "family" -> "Family"
                else -> "Apps"
            }
            AppLang.ZH_TW -> when (category) {
                "video" -> "影音"
                "game" -> "遊戲"
                "tool" -> "工具"
                "launcher" -> "桌面"
                "screensaver" -> "螢幕保護"
                "family" -> "家庭"
                else -> "應用"
            }
            AppLang.JA -> when (category) {
                "video" -> "動画"
                "game" -> "ゲーム"
                "tool" -> "ツール"
                "launcher" -> "ホーム"
                "screensaver" -> "スクリーンセーバー"
                "family" -> "ファミリー"
                else -> "アプリ"
            }
            AppLang.KO -> when (category) {
                "video" -> "동영상"
                "game" -> "게임"
                "tool" -> "도구"
                "launcher" -> "런처"
                "screensaver" -> "화면 보호기"
                "family" -> "가족"
                else -> "앱"
            }
            AppLang.FR -> when (category) {
                "video" -> "Vidéo"
                "game" -> "Jeux"
                "tool" -> "Outils"
                "launcher" -> "Lanceur"
                "screensaver" -> "Écran de veille"
                "family" -> "Famille"
                else -> "Applis"
            }
            AppLang.ES -> when (category) {
                "video" -> "Vídeo"
                "game" -> "Juegos"
                "tool" -> "Utilidades"
                "launcher" -> "Lanzador"
                "screensaver" -> "Salvapantallas"
                "family" -> "Familia"
                else -> "Apps"
            }
            AppLang.DE -> when (category) {
                "video" -> "Video"
                "game" -> "Spiele"
                "tool" -> "Tools"
                "launcher" -> "Launcher"
                "screensaver" -> "Bildschirmschoner"
                "family" -> "Familie"
                else -> "Apps"
            }
            AppLang.PT -> when (category) {
                "video" -> "Vídeo"
                "game" -> "Jogos"
                "tool" -> "Utilitários"
                "launcher" -> "Launcher"
                "screensaver" -> "Protetor de tela"
                "family" -> "Família"
                else -> "Apps"
            }
            AppLang.RU -> when (category) {
                "video" -> "Видео"
                "game" -> "Игры"
                "tool" -> "Утилиты"
                "launcher" -> "Лаунчер"
                "screensaver" -> "Заставка"
                "family" -> "Семья"
                else -> "Приложения"
            }
            AppLang.ZH_CN -> when (category) {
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
        get() = when (AppLocale.activeLang) {
            AppLang.EN -> SUB_CATEGORY_LABELS_EN[subCategory]
            AppLang.ZH_TW -> SUB_CATEGORY_LABELS_ZH_TW[subCategory]
            AppLang.JA -> SUB_CATEGORY_LABELS_JA[subCategory]
            AppLang.KO -> SUB_CATEGORY_LABELS_KO[subCategory]
            AppLang.FR -> SUB_CATEGORY_LABELS_FR[subCategory]
            AppLang.ES -> SUB_CATEGORY_LABELS_ES[subCategory]
            AppLang.DE -> SUB_CATEGORY_LABELS_DE[subCategory]
            AppLang.PT -> SUB_CATEGORY_LABELS_PT[subCategory]
            AppLang.RU -> SUB_CATEGORY_LABELS_RU[subCategory]
            AppLang.ZH_CN -> SUB_CATEGORY_LABELS[subCategory]
        } ?: categoryLabel

    /** Primary micro-badge shown on tiles and detail pages to highlight differentiation. */
    val primaryBadge: String?
        get() = when (AppLocale.activeLang) {
            AppLang.EN -> when {
                isGitHub && "noads" in tags -> "Ad-Free"
                isGitHub -> "Open Source"
                "nas" in tags -> "NAS Pick"
                "official" in tags -> "Official"
                "commercial" in tags -> "Pro"
                else -> null
            }
            AppLang.ZH_TW -> when {
                isGitHub && "noads" in tags -> "開源無廣"
                isGitHub -> "GitHub 開源"
                "nas" in tags -> "NAS 必備"
                "official" in tags -> "官方"
                "commercial" in tags -> "商用"
                else -> null
            }
            AppLang.JA -> when {
                isGitHub && "noads" in tags -> "広告なし"
                isGitHub -> "オープンソース"
                "nas" in tags -> "NAS 定番"
                "official" in tags -> "公式"
                "commercial" in tags -> "商用"
                else -> null
            }
            AppLang.KO -> when {
                isGitHub && "noads" in tags -> "광고 없음"
                isGitHub -> "오픈소스"
                "nas" in tags -> "NAS 추천"
                "official" in tags -> "공식"
                "commercial" in tags -> "상업용"
                else -> null
            }
            AppLang.FR -> when {
                isGitHub && "noads" in tags -> "Sans pub"
                isGitHub -> "Open source"
                "nas" in tags -> "NAS"
                "official" in tags -> "Officiel"
                "commercial" in tags -> "Pro"
                else -> null
            }
            AppLang.ES -> when {
                isGitHub && "noads" in tags -> "Sin anuncios"
                isGitHub -> "Código abierto"
                "nas" in tags -> "Para NAS"
                "official" in tags -> "Oficial"
                "commercial" in tags -> "Pro"
                else -> null
            }
            AppLang.DE -> when {
                isGitHub && "noads" in tags -> "Werbefrei"
                isGitHub -> "Open Source"
                "nas" in tags -> "Für NAS"
                "official" in tags -> "Offiziell"
                "commercial" in tags -> "Pro"
                else -> null
            }
            AppLang.PT -> when {
                isGitHub && "noads" in tags -> "Sem anúncios"
                isGitHub -> "Código aberto"
                "nas" in tags -> "Para NAS"
                "official" in tags -> "Oficial"
                "commercial" in tags -> "Pro"
                else -> null
            }
            AppLang.RU -> when {
                isGitHub && "noads" in tags -> "Без рекламы"
                isGitHub -> "Открытый код"
                "nas" in tags -> "Для NAS"
                "official" in tags -> "Официальное"
                "commercial" in tags -> "Pro"
                else -> null
            }
            AppLang.ZH_CN -> when {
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

val SUB_CATEGORY_LABELS_ZH_TW: Map<String, String> = mapOf(
    "vod_main" to "主流影視",
    "theater_player" to "影院播放器",
    "music_ktv" to "音樂與 K 歌",
    "clean_client" to "清爽與聚合",
    "opera_sports" to "戲曲體育",
    "cloud_stream" to "雲遊戲串流",
    "emulator" to "復古模擬器",
    "casual_board" to "休閒棋牌",
    "action_rpg" to "動作網遊",
    "cast_transfer" to "投屏與快傳",
    "cloud_nas" to "網盤私有雲",
    "launcher_screen" to "桌面與屏保",
    "system_net" to "系統與網路",
    "input_office" to "瀏覽與辦公",
    "commercial" to "商用大屏",
    "kids_early" to "幼兒啟蒙",
    "k12_study" to "同步課堂",
    "fitness_dance" to "健身與舞蹈",
    "smart_home" to "安防居家",
    "news_finance" to "新聞財經",
)

val SUB_CATEGORY_LABELS_JA: Map<String, String> = mapOf(
    "vod_main" to "動画配信",
    "theater_player" to "シアター再生",
    "music_ktv" to "音楽・カラオケ",
    "clean_client" to "快適プレイヤー",
    "opera_sports" to "スポーツ・キッズ",
    "cloud_stream" to "クラウドゲーム",
    "emulator" to "レトロエミュ",
    "casual_board" to "カジュアル",
    "action_rpg" to "アクション",
    "cast_transfer" to "キャスト・転送",
    "cloud_nas" to "クラウド・NAS",
    "launcher_screen" to "ホーム・壁紙",
    "system_net" to "システム管理",
    "input_office" to "ブラウザ・入力",
    "commercial" to "業務用",
    "kids_early" to "知育・幼児",
    "k12_study" to "学習・教養",
    "fitness_dance" to "フィットネス",
    "smart_home" to "スマートホーム",
    "news_finance" to "ニュース・経済",
)

val SUB_CATEGORY_LABELS_KO: Map<String, String> = mapOf(
    "vod_main" to "인기 OTT",
    "theater_player" to "미디어 플레이어",
    "music_ktv" to "음악 · 노래방",
    "clean_client" to "클린 클라이언트",
    "opera_sports" to "스포츠 · 키즈",
    "cloud_stream" to "클라우드 게임",
    "emulator" to "레트로 에뮬",
    "casual_board" to "캐주얼 · 보드",
    "action_rpg" to "액션 · RPG",
    "cast_transfer" to "미러링 · 전송",
    "cloud_nas" to "클라우드 · NAS",
    "launcher_screen" to "런처 · 화면보호기",
    "system_net" to "시스템 · 네트워크",
    "input_office" to "브라우저 · 입력기",
    "commercial" to "상업용 사이니지",
    "kids_early" to "유아 교육",
    "k12_study" to "학습 · 과학",
    "fitness_dance" to "피트니스",
    "smart_home" to "스마트 홈",
    "news_finance" to "뉴스 · 금융",
)

val SUB_CATEGORY_LABELS_FR: Map<String, String> = mapOf(
    "vod_main" to "Streaming VOD",
    "theater_player" to "Lecteur média",
    "music_ktv" to "Musique & KTV",
    "clean_client" to "Client épuré",
    "opera_sports" to "Sports & Enfants",
    "cloud_stream" to "Cloud Gaming",
    "emulator" to "Émulateur rétro",
    "casual_board" to "Détente",
    "action_rpg" to "Action & RPG",
    "cast_transfer" to "Cast & Partage",
    "cloud_nas" to "Cloud & NAS",
    "launcher_screen" to "Lanceur",
    "system_net" to "Système & Réseau",
    "input_office" to "Navigateur & Clavier",
    "commercial" to "Affichage Pro",
    "kids_early" to "Éveil",
    "k12_study" to "Éducation",
    "fitness_dance" to "Fitness",
    "smart_home" to "Maison connectée",
    "news_finance" to "Actus & Finance",
)

private val SUB_CATEGORY_LABELS_ES = mapOf(
    "vod_main" to "Vídeo a la carta",
    "theater_player" to "Reproductores",
    "music_ktv" to "Música y karaoke",
    "clean_client" to "Sin anuncios",
    "opera_sports" to "Deportes e infantil",
    "cloud_stream" to "Juego en la nube",
    "emulator" to "Emuladores retro",
    "casual_board" to "Casuales y de mesa",
    "action_rpg" to "Acción y rol",
    "cast_transfer" to "Enviar y compartir",
    "cloud_nas" to "Nube y NAS",
    "launcher_screen" to "Lanzadores",
    "system_net" to "Sistema y red",
    "input_office" to "Navegación y oficina",
    "commercial" to "Uso comercial",
    "kids_early" to "Preescolar",
    "k12_study" to "Educación",
    "fitness_dance" to "Ejercicio y baile",
    "smart_home" to "Hogar inteligente",
    "news_finance" to "Noticias y finanzas",
)

private val SUB_CATEGORY_LABELS_DE = mapOf(
    "vod_main" to "Streaming",
    "theater_player" to "Mediaplayer",
    "music_ktv" to "Musik & Karaoke",
    "clean_client" to "Werbefreie Apps",
    "opera_sports" to "Sport & Kinder",
    "cloud_stream" to "Cloud-Gaming",
    "emulator" to "Retro-Emulatoren",
    "casual_board" to "Brettspiele & mehr",
    "action_rpg" to "Action & RPG",
    "cast_transfer" to "Übertragen & Teilen",
    "cloud_nas" to "Cloud & NAS",
    "launcher_screen" to "Launcher",
    "system_net" to "System & Netzwerk",
    "input_office" to "Browser & Büro",
    "commercial" to "Geschäftlich",
    "kids_early" to "Frühförderung",
    "k12_study" to "Bildung",
    "fitness_dance" to "Fitness & Tanz",
    "smart_home" to "Smart Home",
    "news_finance" to "News & Finanzen",
)

private val SUB_CATEGORY_LABELS_PT = mapOf(
    "vod_main" to "Streaming",
    "theater_player" to "Reprodutores",
    "music_ktv" to "Música e karaokê",
    "clean_client" to "Sem anúncios",
    "opera_sports" to "Esportes e infantil",
    "cloud_stream" to "Jogos na nuvem",
    "emulator" to "Emuladores retrô",
    "casual_board" to "Casuais e de mesa",
    "action_rpg" to "Ação e RPG",
    "cast_transfer" to "Transmitir e enviar",
    "cloud_nas" to "Nuvem e NAS",
    "launcher_screen" to "Launchers",
    "system_net" to "Sistema e rede",
    "input_office" to "Navegação e escritório",
    "commercial" to "Uso comercial",
    "kids_early" to "Pré-escola",
    "k12_study" to "Educação",
    "fitness_dance" to "Exercício e dança",
    "smart_home" to "Casa inteligente",
    "news_finance" to "Notícias e finanças",
)

private val SUB_CATEGORY_LABELS_RU = mapOf(
    "vod_main" to "Онлайн-кинотеатры",
    "theater_player" to "Медиаплееры",
    "music_ktv" to "Музыка и караоке",
    "clean_client" to "Без рекламы",
    "opera_sports" to "Спорт и детям",
    "cloud_stream" to "Облачные игры",
    "emulator" to "Ретроэмуляторы",
    "casual_board" to "Настольные игры",
    "action_rpg" to "Экшен и RPG",
    "cast_transfer" to "Трансляция и обмен",
    "cloud_nas" to "Облако и NAS",
    "launcher_screen" to "Лаунчеры",
    "system_net" to "Система и сеть",
    "input_office" to "Браузер и офис",
    "commercial" to "Для бизнеса",
    "kids_early" to "Для малышей",
    "k12_study" to "Образование",
    "fitness_dance" to "Фитнес и танцы",
    "smart_home" to "Умный дом",
    "news_finance" to "Новости и финансы",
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
        if (k >= 100) "${k.toInt()}k" else "${"%.1f".format(AppLocale.activeLang.locale, k)}k"
    }
    else -> n.toString()
}

fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return when (AppLocale.activeLang) {
        AppLang.EN -> "Unknown"
        AppLang.JA -> "不明"
        AppLang.KO -> "알 수 없음"
        AppLang.FR -> "Inconnu"
        AppLang.ES -> "Desconocido"
        AppLang.DE -> "Unbekannt"
        AppLang.PT -> "Desconhecido"
        AppLang.RU -> "Неизвестно"
        AppLang.ZH_TW, AppLang.ZH_CN -> "未知"
    }
    val mb = bytes / 1048576.0
    return if (mb >= 100) "${mb.toInt()} MB" else "${"%.1f".format(AppLocale.activeLang.locale, mb)} MB"
}

fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return ""
    val kb = bytesPerSec / 1024.0
    return when {
        kb >= 1024.0 -> "${"%.1f".format(AppLocale.activeLang.locale, kb / 1024.0)} MB/s"
        kb >= 100.0 -> "${kb.toInt()} KB/s"
        else -> "${kb.coerceAtLeast(1.0).toInt()} KB/s"
    }
}

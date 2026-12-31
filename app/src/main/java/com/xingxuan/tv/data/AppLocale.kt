package com.xingxuan.tv.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.xingxuan.tv.R
import java.util.Locale

enum class AppLang(val locale: Locale) {
    ZH_CN(Locale.SIMPLIFIED_CHINESE),
    ZH_TW(Locale.TRADITIONAL_CHINESE),
    EN(Locale.ENGLISH),
    JA(Locale.JAPANESE),
    KO(Locale.KOREAN),
    FR(Locale.FRENCH),
    ES(Locale.forLanguageTag("es")),
    DE(Locale.GERMAN),
    PT(Locale.forLanguageTag("pt")),
    RU(Locale.forLanguageTag("ru")),
}

/** Stable preference keys, locale and native labels in TV selector order. */
enum class LanguageMode(val prefValue: String, val lang: AppLang?, @StringRes val label: Int) {
    SYSTEM("system", null, R.string.lang_system),
    ZH("zh", AppLang.ZH_CN, R.string.lang_zh),
    ZH_TW("zh-Hant", AppLang.ZH_TW, R.string.lang_zh_tw),
    EN("en", AppLang.EN, R.string.lang_en),
    JA("ja", AppLang.JA, R.string.lang_ja),
    KO("ko", AppLang.KO, R.string.lang_ko),
    FR("fr", AppLang.FR, R.string.lang_fr),
    ES("es", AppLang.ES, R.string.lang_es),
    DE("de", AppLang.DE, R.string.lang_de),
    PT("pt", AppLang.PT, R.string.lang_pt),
    RU("ru", AppLang.RU, R.string.lang_ru);

    companion object {
        fun fromPref(value: String?): LanguageMode =
            entries.firstOrNull { it.prefValue == value } ?: SYSTEM
    }
}

/**
 * Manages app language preferences on API 23 and later.
 * - [wrapContext] is called in `MainActivity.attachBaseContext` so Android loads the matching `values-*` dir.
 * - [localizedContext] lets Application-scoped components (e.g. `InstallManager`) resolve strings in the active locale.
 * - [activeLang] lets pure model/formatter helpers stay consistent with the selected locale without requiring a Context.
 */
object AppLocale {
    private const val PREFS = "app_locale"
    private const val KEY_MODE = "mode"

    @Volatile
    var currentMode: LanguageMode = LanguageMode.SYSTEM
        private set

    @Volatile
    var activeLang: AppLang = AppLang.ZH_CN
        private set

    val isEnglish: Boolean
        get() = activeLang == AppLang.EN

    fun init(context: Context) {
        val mode = readMode(context)
        currentMode = mode
        activeLang = resolveLang(mode)
    }

    fun readMode(context: Context): LanguageMode {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, null)
        return LanguageMode.fromPref(raw)
    }

    fun setMode(context: Context, mode: LanguageMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_MODE, mode.prefValue)
        }
        currentMode = mode
        activeLang = resolveLang(mode)
    }

    fun wrapContext(base: Context): Context {
        init(base)
        return localizedContext(base)
    }

    fun localizedContext(base: Context): Context {
        val locale = currentMode.lang?.locale ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    private fun resolveLang(mode: LanguageMode): AppLang {
        mode.lang?.let { return it }
        @Suppress("DEPRECATION")
        val system = Resources.getSystem().configuration.locale ?: Locale.getDefault()
        return systemLanguage(system)
    }

    internal fun systemLanguage(locale: Locale): AppLang {
        if (locale.language == "zh") {
            return if (locale.script.equals("Hant", ignoreCase = true) ||
                (locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO"))
            ) AppLang.ZH_TW else AppLang.ZH_CN
        }
        return AppLang.entries.firstOrNull { it.locale.language == locale.language } ?: AppLang.ZH_CN
    }
}

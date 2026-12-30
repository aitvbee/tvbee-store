package com.xingxuan.tv.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.core.content.edit
import java.util.Locale

enum class LanguageMode(val prefValue: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en");

    companion object {
        fun fromPref(value: String?): LanguageMode =
            entries.firstOrNull { it.prefValue == value } ?: SYSTEM
    }
}

/**
 * Manages app language preference (System / Chinese / English) in a minSdk = 23 compatible way.
 * - [wrapContext] is called in `MainActivity.attachBaseContext` so Android loads `values/` or `values-en/`.
 * - [localizedContext] lets Application-scoped components (e.g. `InstallManager`) resolve strings in the active locale.
 * - [isEnglish] lets pure model/formatter helpers stay consistent with the selected locale without requiring a Context.
 */
object AppLocale {
    private const val PREFS = "app_locale"
    private const val KEY_MODE = "mode"

    @Volatile
    var currentMode: LanguageMode = LanguageMode.SYSTEM
        private set

    @Volatile
    var isEnglish: Boolean = false
        private set

    fun init(context: Context) {
        val mode = readMode(context)
        currentMode = mode
        isEnglish = resolveIsEnglish(mode)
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
        isEnglish = resolveIsEnglish(mode)
    }

    fun wrapContext(base: Context): Context {
        val mode = readMode(base)
        currentMode = mode
        isEnglish = resolveIsEnglish(mode)
        val locale = targetLocale(mode) ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    fun localizedContext(base: Context): Context {
        val locale = targetLocale(currentMode) ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    private fun targetLocale(mode: LanguageMode): Locale? = when (mode) {
        LanguageMode.SYSTEM -> null
        LanguageMode.ZH -> Locale.SIMPLIFIED_CHINESE
        LanguageMode.EN -> Locale.ENGLISH
    }

    private fun resolveIsEnglish(mode: LanguageMode): Boolean = when (mode) {
        LanguageMode.ZH -> false
        LanguageMode.EN -> true
        LanguageMode.SYSTEM -> {
            val sysLocale = Resources.getSystem().configuration.let { cfg ->
                @Suppress("DEPRECATION")
                cfg.locale
            } ?: Locale.getDefault()
            sysLocale.language.equals("en", ignoreCase = true)
        }
    }
}

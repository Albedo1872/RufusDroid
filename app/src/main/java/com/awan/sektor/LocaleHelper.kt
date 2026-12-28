package com.awan.sektor

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val tag: String, val nativeName: String, val shortCode: String) {
    SYSTEM("", "", "Auto"),
    ENGLISH("en", "English", "EN"),
    INDONESIAN("id", "Bahasa Indonesia", "ID"),
    MALAY("ms", "Bahasa Melayu", "MS"),
    SPANISH("es", "Español", "ES"),
    PORTUGUESE_BR("pt-BR", "Português (Brasil)", "PT"),
    RUSSIAN("ru", "Русский", "RU"),
    CHINESE_CN("zh-CN", "简体中文", "ZH"),
    HINDI("hi", "हिन्दी", "HI"),
    VIETNAMESE("vi", "Tiếng Việt", "VI"),
    TURKISH("tr", "Türkçe", "TR");

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            if (tag.isNullOrBlank()) return SYSTEM
            val norm = tag.replace('_', '-').lowercase(Locale.US)
            return when {
                norm == "in" || norm.startsWith("in-") || norm == "id" || norm.startsWith("id-") -> INDONESIAN
                norm.startsWith("ms") -> MALAY
                norm.startsWith("es") -> SPANISH
                norm.startsWith("pt") -> PORTUGUESE_BR
                norm.startsWith("ru") -> RUSSIAN
                norm.startsWith("zh") -> CHINESE_CN
                norm.startsWith("hi") -> HINDI
                norm.startsWith("vi") -> VIETNAMESE
                norm.startsWith("tr") -> TURKISH
                norm.startsWith("en") -> ENGLISH
                else -> SYSTEM
            }
        }
    }
}

object LocaleHelper {
    private const val PREFS_NAME = "sektor_prefs"
    private const val KEY_APP_LANGUAGE = "app_language"

    fun getSavedLanguage(context: Context): AppLanguage {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val lm = context.getSystemService(LocaleManager::class.java)
                val locales = lm?.applicationLocales
                if (locales != null && !locales.isEmpty) {
                    AppLanguage.fromTag(locales.get(0)?.toLanguageTag())
                } else {
                    AppLanguage.SYSTEM
                }
            } else {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                AppLanguage.fromTag(prefs.getString(KEY_APP_LANGUAGE, ""))
            }
        }.getOrDefault(AppLanguage.SYSTEM)
    }

    /**
     * Menyimpan & menerapkan bahasa pilihan.
     * Mengembalikan `true` jika caller perlu memanggil `activity.recreate()` (Android 8–12).
     */
    fun setLanguage(context: Context, language: AppLanguage): Boolean {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_APP_LANGUAGE, language.tag)
                .commit()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            if (lm != null) {
                lm.applicationLocales = if (language == AppLanguage.SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
            }
            return false
        }
        return true
    }

    /**
     * Membungkus Context pada `attachBaseContext` untuk Android 8–12.
     * Di Android 13+, sistem sudah menerapkan `LocaleManager.applicationLocales` secara otomatis.
     */
    fun wrapContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        return runCatching {
            val prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lang = AppLanguage.fromTag(prefs.getString(KEY_APP_LANGUAGE, ""))
            if (lang == AppLanguage.SYSTEM) return@runCatching base
            val locale = Locale.forLanguageTag(lang.tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            config.setLayoutDirection(locale)
            base.createConfigurationContext(config)
        }.getOrDefault(base)
    }
}

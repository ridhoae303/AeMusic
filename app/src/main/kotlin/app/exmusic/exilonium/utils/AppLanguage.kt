package app.exmusic.exilonium.utils

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(
    val localeTag: String,
    val displayName: String
) {
    SystemDefault("", "System default"),
    English("en", "English"),
    Arabic("ar", "العربية"),
    Indonesian("id", "Bahasa Indonesia"),
    Spanish("es", "Español"),
    German("de", "Deutsch"),
    Estonian("et", "Eesti"),
    Catalan("ca", "Català"),
    French("fr", "Français"),
    Hindi("hi-IN", "हिन्दी"),
    Italian("it", "Italiano"),
    Japanese("ja", "日本語"),
    Dutch("nl", "Nederlands"),
    PortugueseBrazil("pt-BR", "Português (Brasil)"),
    Russian("ru", "Русский"),
    Turkish("tr", "Türkçe"),
    Chinese("zh", "简体中文"),
    SerbianCyrillic("sr-Cyrl", "Српски (ћирилица)"),
    SerbianLatin("sr-Latn", "Srpski (latinica)");

    companion object {
        fun fromTag(tag: String): AppLanguage {
            val requestedLocale = Locale.forLanguageTag(tag.replace('_', '-'))
            return entries.firstOrNull { language ->
                if (language == SystemDefault) {
                    tag.isBlank()
                } else {
                    val optionLocale = Locale.forLanguageTag(language.localeTag)
                    language.localeTag.equals(tag, ignoreCase = true) ||
                        (optionLocale.language.equals(requestedLocale.language, ignoreCase = true) &&
                            (optionLocale.script.isBlank() || requestedLocale.script.isBlank() ||
                                optionLocale.script.equals(requestedLocale.script, ignoreCase = true)))
                }
            } ?: SystemDefault
        }
    }
}

/** Applies the user-selected language on Android versions without native per-app locales. */
fun Context.withStoredAppLocale(): Context {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return this

    val languageTag = getSharedPreferences("preferences", Context.MODE_PRIVATE)
        .getString("appLanguageTag", null)
        .orEmpty()
    if (languageTag.isBlank()) return this

    val locale = Locale.forLanguageTag(languageTag)
    if (locale.language.isBlank()) return this

    val configuration = Configuration(resources.configuration).apply {
        setLocales(LocaleList(locale))
        setLayoutDirection(locale)
    }
    return createConfigurationContext(configuration)
}

/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * The language the app is displayed in when it does not follow the device language.
 *
 * The preferences (`UseSystemLanguageKey`, `AppLanguageKey`) are the source of truth. Because they
 * load asynchronously, the resolved language is mirrored in a small SharedPreferences file that can
 * be read synchronously at process start, before any activity, service or widget asks for a string.
 *
 * The override is applied in two places:
 * - the application resources, which services, broadcast receivers and widgets share, so
 *   notifications, widgets and Android Auto use the chosen language;
 * - each activity's base context, through [wrap].
 */
object AppLanguage {
    data class Language(
        val tag: String,
        val nativeName: String,
    )

    const val DEFAULT_TAG = "en"

    /** One entry per `values-*` resource folder, plus English. Tags are BCP 47 language tags. */
    val supported: List<Language> =
        listOf(
            Language("en", "English"),
            Language("apc", "عربي شامي"),
            Language("ar", "العربية"),
            Language("ar-EG", "العربية (مصر)"),
            Language("as", "অসমীয়া"),
            Language("az", "Azərbaycanca"),
            Language("azb", "تۆرکجه"),
            Language("cs", "Čeština"),
            Language("de-DE", "Deutsch"),
            Language("es", "Español"),
            Language("et", "Eesti"),
            Language("fa", "فارسی"),
            Language("fr", "Français"),
            Language("hi", "हिन्दी"),
            Language("hu", "Magyar"),
            Language("id-ID", "Bahasa Indonesia"),
            Language("it", "Italiano"),
            Language("iw", "עברית"),
            Language("ja", "日本語"),
            Language("jv", "Basa Jawa"),
            Language("kmr", "Kurdî (Kurmancî)"),
            Language("ko", "한국어"),
            Language("mai", "मैथिली"),
            Language("ml", "മലയാളം"),
            Language("ms", "Bahasa Melayu"),
            Language("my", "မြန်မာ"),
            Language("nl", "Nederlands"),
            Language("pl", "Polski"),
            Language("pt", "Português"),
            Language("pt-BR", "Português (Brasil)"),
            Language("ro", "Română"),
            Language("ru", "Русский"),
            Language("sa", "संस्कृतम्"),
            Language("sc", "Sardu"),
            Language("si", "සිංහල"),
            Language("sl", "Slovenščina"),
            Language("sv", "Svenska"),
            Language("ta", "தமிழ்"),
            Language("th", "ไทย"),
            Language("tl", "Tagalog"),
            Language("tr", "Türkçe"),
            Language("uk", "Українська"),
            Language("ur", "اردو"),
            Language("uz", "Oʻzbekcha"),
            Language("vi", "Tiếng Việt"),
            Language("zh-CN", "简体中文"),
            Language("zh-TW", "繁體中文"),
        )

    private const val MIRROR_FILE = "app_language"
    private const val MIRROR_KEY = "tag"

    private val overrideTag = MutableStateFlow<String?>(null)

    /** The language tag the app is forced to, or null while it follows the device language. */
    val tag: StateFlow<String?> = overrideTag.asStateFlow()

    private fun isSupported(tag: String): Boolean = supported.any { it.tag == tag }

    /** Resolves the two preferences into the tag to force, or null to follow the device language. */
    fun tagFor(
        useSystemLanguage: Boolean,
        savedTag: String?,
    ): String? =
        if (useSystemLanguage) {
            null
        } else {
            savedTag?.takeIf(::isSupported) ?: DEFAULT_TAG
        }

    fun nativeName(tag: String): String = supported.firstOrNull { it.tag == tag }?.nativeName ?: tag

    /** Reads the mirrored language and applies it. Call once, first thing in `Application.onCreate`. */
    fun initialize(application: Context) {
        val stored =
            application
                .getSharedPreferences(MIRROR_FILE, Context.MODE_PRIVATE)
                .getString(MIRROR_KEY, null)
        overrideTag.value = stored?.takeIf(::isSupported)
        applyToApplication(application)
    }

    /** Applies [newTag] app-wide and mirrors it for the next process start. No-op when unchanged. */
    fun update(
        application: Context,
        newTag: String?,
    ) {
        if (overrideTag.value == newTag) return
        application
            .getSharedPreferences(MIRROR_FILE, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (newTag == null) remove(MIRROR_KEY) else putString(MIRROR_KEY, newTag)
            }.apply()
        overrideTag.value = newTag
        applyToApplication(application)
    }

    /** The system resets the application resources on every configuration change; put the override back. */
    fun reapply(application: Context) {
        if (overrideTag.value != null) applyToApplication(application)
    }

    /** Returns [base] forced to [tag], for `Activity.attachBaseContext`; [base] itself when [tag] is null. */
    fun wrap(
        base: Context,
        tag: String?,
    ): Context {
        tag ?: return base
        val override = Configuration().apply { setLocale(Locale.forLanguageTag(tag)) }
        return base.createConfigurationContext(override)
    }

    @Suppress("DEPRECATION")
    private fun applyToApplication(application: Context) {
        val resources = application.resources
        val config = Configuration(resources.configuration)
        val tag = overrideTag.value
        if (tag != null) {
            config.setLocale(Locale.forLanguageTag(tag))
        } else {
            config.setLocales(Resources.getSystem().configuration.locales)
        }
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}

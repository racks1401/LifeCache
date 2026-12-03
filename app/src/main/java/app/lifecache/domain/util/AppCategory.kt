package app.lifecache.domain.util

/** Simple app categories used for app-activity labels. */
enum class AppCategory { PRESENTATION, MESSAGING, BROWSER, NOTES, OTHER }

/**
 * Maps a package name to a category with a small table of common apps.
 * [platformCategory] is ApplicationInfo.category passed in as a plain Int
 * (so this stays free of android.* imports); see [PlatformCategory].
 */
object AppCategorizer {
    /** Mirrors the ApplicationInfo.CATEGORY_* values used as a fallback. */
    object PlatformCategory {
        const val SOCIAL = 4
        const val PRODUCTIVITY = 7
    }

    private val known: Map<String, AppCategory> = mapOf(
        "com.google.android.apps.docs.editors.slides" to AppCategory.PRESENTATION,
        "com.microsoft.office.powerpoint" to AppCategory.PRESENTATION,
        "cn.wps.moffice_eng" to AppCategory.PRESENTATION,
        "com.whatsapp" to AppCategory.MESSAGING,
        "org.telegram.messenger" to AppCategory.MESSAGING,
        "org.thoughtcrime.securesms" to AppCategory.MESSAGING,
        "com.google.android.apps.messaging" to AppCategory.MESSAGING,
        "com.instagram.android" to AppCategory.MESSAGING,
        "com.discord" to AppCategory.MESSAGING,
        "com.slack" to AppCategory.MESSAGING,
        "com.android.chrome" to AppCategory.BROWSER,
        "org.mozilla.firefox" to AppCategory.BROWSER,
        "com.brave.browser" to AppCategory.BROWSER,
        "com.microsoft.emmx" to AppCategory.BROWSER,
        "com.sec.android.app.sbrowser" to AppCategory.BROWSER,
        "com.google.android.keep" to AppCategory.NOTES,
        "com.samsung.android.app.notes" to AppCategory.NOTES,
        "com.microsoft.office.onenote" to AppCategory.NOTES,
        "md.obsidian" to AppCategory.NOTES,
        "com.notion.id" to AppCategory.NOTES,
    )

    fun categorize(packageName: String, platformCategory: Int? = null): AppCategory =
        known[packageName] ?: when (platformCategory) {
            PlatformCategory.SOCIAL -> AppCategory.MESSAGING
            PlatformCategory.PRODUCTIVITY -> AppCategory.NOTES
            else -> AppCategory.OTHER
        }
}
